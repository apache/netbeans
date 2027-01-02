/*
 * Licensed to the Apache Software Foundation (ASF) under one
 * or more contributor license agreements.  See the NOTICE file
 * distributed with this work for additional information
 * regarding copyright ownership.  The ASF licenses this file
 * to you under the Apache License, Version 2.0 (the
 * "License"); you may not use this file except in compliance
 * with the License.  You may obtain a copy of the License at
 *
 *   http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing,
 * software distributed under the License is distributed on an
 * "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
 * KIND, either express or implied.  See the License for the
 * specific language governing permissions and limitations
 * under the License.
 */
package org.netbeans.modules.acp.mcp;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.netbeans.modules.acp.mcp.spi.McpToolRegistry;
import org.openide.awt.NotificationDisplayer;
import org.openide.util.NbBundle;

/**
 * Owns the MCP transports of the IDE and the session tokens they share. Each
 * transport starts on first use: the HTTP server at the configured
 * {@link McpHttpEndpoint}, by default any free port of {@code 127.0.0.1}, the
 * socket server in {@link McpSocketServer#defaultDirectory()}.
 * Free of ACP types: {@link McpServerProviderImpl} turns what it returns into
 * ACP server descriptions.
 */
@NbBundle.Messages({
    "TTL_McpServerFailed=MCP server unavailable",
    "# {0} - endpoint URL",
    "# {1} - reason",
    "MSG_HttpStartFailed=The MCP server could not listen at {0}: {1}. Agents get the IDE tools over stdio instead. "
            + "Change the endpoint in Options > Miscellaneous > MCP Server.",
    "# {0} - new endpoint URL",
    "# {1} - reason",
    "# {2} - current URL",
    "MSG_HttpMoveFailed=The MCP server could not move to {0}: {1}. It still listens at {2}.",
    "# {0} - new endpoint URL",
    "# {1} - reason",
    "# {2} - former URL",
    "MSG_HttpMoveFailedStopped=The MCP server could not move to {0}: {1}, nor go back to {2}. "
            + "Agents get no IDE tools over HTTP.",
    "TTL_McpServerRemote=MCP server reachable from the network",
    "# {0} - URL",
    "MSG_HttpRemote=The MCP server listens at {0}: other machines on that network can reach it, and the "
            + "session tokens travel unencrypted over HTTP. Use it on a trusted network only."
})
public final class McpServerManager {

    private static final Logger LOG = Logger.getLogger(McpServerManager.class.getName());
    private static final McpServerManager INSTANCE = new McpServerManager();

    private final McpToolRegistry registry;
    private final McpSessionTokens tokens;
    private final McpHttpServer httpServer;
    private final McpSocketServer socketServer;
    private final Consumer<String> failures;
    private final Consumer<String> warnings;
    /** The endpoint beyond loopback the user was warned about: once per endpoint. */
    private McpHttpEndpoint warnedRemote;
    /**
     * The endpoint whose failure the user was last told about, until the
     * server starts: sessions that start meanwhile fail silently on it.
     */
    private McpHttpEndpoint reportedFailure;

    private McpServerManager() {
        this(McpHttpServer::new, McpServerManager::notifyFailure, McpServerManager::notifyWarning);
    }

    /**
     * For the tests.
     *
     * @param httpServers makes the HTTP server from the shared tokens and handler
     * @param failures    tells the user why the HTTP server is unavailable
     * @param warnings    warns the user that the HTTP server is reachable from the network
     */
    McpServerManager(BiFunction<McpSessionTokens, McpMessageHandler, McpHttpServer> httpServers,
            Consumer<String> failures, Consumer<String> warnings) {
        this.registry = McpToolRegistry.getInstance();
        this.tokens = new McpSessionTokens(registry);
        McpMessageHandler handler = new McpMessageHandler(registry);
        this.httpServer = httpServers.apply(tokens, handler);
        this.socketServer = new McpSocketServer(tokens, handler);
        this.failures = failures;
        this.warnings = warnings;
    }

    public static McpServerManager getInstance() {
        return INSTANCE;
    }

    /**
     * Starts the HTTP server if needed.
     *
     * @return its URL, or {@code null} if it could not be started
     */
    public synchronized String ensureHttpRunning() {
        return ensureHttpRunning(McpHttpEndpoint.load());
    }

    /**
     * Starts the server at the endpoint if it is not running. A failure is
     * notified once per endpoint: each session would otherwise notify it again
     * while the port stays in use.
     */
    synchronized String ensureHttpRunning(McpHttpEndpoint endpoint) {
        if (!httpServer.isRunning()) {
            String failure = startHttp(endpoint, endpoint.port());
            if (failure != null) {
                if (!endpoint.equals(reportedFailure)) {
                    report(endpoint, Bundle.MSG_HttpStartFailed(display(endpoint), failure));
                }
                return null;
            }
        }
        return httpServer.getUrl();
    }

    /**
     * A runtime exception is caught too: a move that fails must still go back
     * to the former endpoint, and tell the user.
     *
     * @return why the server did not start, or {@code null} if it did
     */
    private String startHttp(McpHttpEndpoint endpoint, int port) {
        try {
            httpServer.start(endpoint, port);
            reportedFailure = null;
            if (!endpoint.isLoopback() && !endpoint.equals(warnedRemote)) {
                warnedRemote = endpoint;
                String url = httpServer.getUrl();
                String message = Bundle.MSG_HttpRemote(url != null ? url : display(endpoint));
                LOG.warning(message);
                warnings.accept(message);
            }
            return null;
        } catch (IOException ex) {
            LOG.log(Level.FINE, "Failed to start MCP server at " + display(endpoint), ex);
            return ex.getMessage() != null ? ex.getMessage() : ex.toString();
        } catch (RuntimeException ex) {
            LOG.log(Level.WARNING, "Failed to start MCP server at " + display(endpoint), ex);
            return ex.toString();
        }
    }

    /** Tells the user, and remembers it, that the server is unavailable at the endpoint. */
    private void report(McpHttpEndpoint failed, String message) {
        LOG.warning(message);
        reportedFailure = failed;
        failures.accept(message);
    }

    private static String display(McpHttpEndpoint endpoint) {
        return endpoint.describe();
    }

    private static void notifyWarning(String details) {
        NotificationDisplayer.getDefault().notify(Bundle.TTL_McpServerRemote(),
                NotificationDisplayer.Priority.NORMAL.getIcon(), details, null,
                NotificationDisplayer.Priority.NORMAL, NotificationDisplayer.Category.WARNING);
    }

    private static void notifyFailure(String details) {
        NotificationDisplayer.getDefault().notify(Bundle.TTL_McpServerFailed(),
                NotificationDisplayer.Priority.HIGH.getIcon(), details, null,
                NotificationDisplayer.Priority.HIGH, NotificationDisplayer.Category.ERROR);
    }

    /**
     * Moves a running HTTP server to the configured endpoint, if it changed.
     * Sessions keep their tokens, but agents connected to the former URL lose
     * the tools until their session starts again. If the server cannot listen
     * at the new endpoint, it goes back to the former one, and a notification
     * tells the user.
     */
    public synchronized void applyHttpEndpoint() {
        applyHttpEndpoint(McpHttpEndpoint.load());
    }

    synchronized void applyHttpEndpoint(McpHttpEndpoint endpoint) {
        if (!httpServer.isRunning() || endpoint.equals(httpServer.getEndpoint())) {
            return;
        }
        McpHttpEndpoint previous = httpServer.getEndpoint();
        int previousPort = httpServer.getPort();
        String previousUrl = httpServer.getUrl();
        LOG.log(Level.INFO, "MCP server endpoint changed, restarting it at {0}", display(endpoint));
        httpServer.stop();
        String failure = startHttp(endpoint, endpoint.port());
        if (failure == null) {
            return;
        }
        // Back to the former endpoint, as configured, on the port it had: the
        // agents keep their URL, and applying the former endpoint again does not
        // restart it. On any free port if that one was taken meanwhile.
        if (startHttp(previous, previousPort) == null
                || (previous.port() == McpHttpEndpoint.ANY_PORT
                        && startHttp(previous, McpHttpEndpoint.ANY_PORT) == null)) {
            report(endpoint, Bundle.MSG_HttpMoveFailed(display(endpoint), failure, httpServer.getUrl()));
        } else {
            report(endpoint, Bundle.MSG_HttpMoveFailedStopped(display(endpoint), failure, previousUrl));
        }
    }

    /**
     * Does not wait for a start or stop in progress, so that the EDT can call it.
     *
     * @return the URL of the running HTTP server, or {@code null} if it is not running
     */
    public String getHttpUrl() {
        return httpServer.getUrl();
    }

    /**
     * Does not wait for a start or stop in progress, so that the EDT can call it.
     * After a failed move, the server runs at its former endpoint: this one then
     * differs from the configured endpoint.
     *
     * @return the endpoint of the running HTTP server, or {@code null} if it is not running
     */
    public McpHttpEndpoint getHttpEndpoint() {
        return httpServer.getEndpoint();
    }

    /**
     * Starts the socket server if needed.
     *
     * @return the path of its socket, or {@code null} if it could not be started
     */
    public synchronized Path ensureSocketRunning() {
        if (!socketServer.isRunning()) {
            try {
                socketServer.start(McpSocketServer.defaultDirectory());
            } catch (IOException | RuntimeException ex) {
                LOG.log(Level.WARNING, "Failed to start MCP socket server", ex);
                return null;
            }
        }
        return socketServer.getSocketPath();
    }

    /**
     * Issues a session token, valid on every transport until {@link #removeSession}.
     * The session's tools keep to the open projects in its folder, plus the
     * further allowed folders.
     *
     * @param enabledTools  the tools of the session, or {@code null} for the default tools
     * @param workspace     the session's folder, or {@code null} for all open projects
     * @param allowedWrites further folders the session's tools may change
     */
    public String createSession(Set<String> enabledTools, Path workspace, List<Path> allowedWrites) {
        return tokens.create(enabledTools, workspace, allowedWrites);
    }

    public void removeSession(String bearerToken) {
        tokens.remove(bearerToken);
    }

    public synchronized void stop() {
        httpServer.stop();
        reportedFailure = null;
        socketServer.stop();
        tokens.clear();
    }

    public McpToolRegistry getRegistry() {
        return registry;
    }
}
