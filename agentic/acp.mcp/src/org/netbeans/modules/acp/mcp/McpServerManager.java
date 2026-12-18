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
import java.util.logging.Level;
import java.util.logging.Logger;
import org.netbeans.modules.acp.mcp.spi.McpToolRegistry;

/**
 * Owns the MCP transports of the IDE and the session tokens they share. Each
 * transport starts on first use: the HTTP server on a free port of
 * {@code 127.0.0.1}, the socket server in {@link McpSocketServer#defaultDirectory()}.
 * Free of ACP types: {@link McpServerProviderImpl} turns what it returns into
 * ACP server descriptions.
 */
public final class McpServerManager {

    private static final Logger LOG = Logger.getLogger(McpServerManager.class.getName());
    private static final McpServerManager INSTANCE = new McpServerManager();

    private final McpToolRegistry registry;
    private final McpSessionTokens tokens;
    private final McpHttpServer httpServer;
    private final McpSocketServer socketServer;

    private McpServerManager() {
        this.registry = McpToolRegistry.getInstance();
        this.tokens = new McpSessionTokens(registry);
        McpMessageHandler handler = new McpMessageHandler(registry);
        this.httpServer = new McpHttpServer(tokens, handler);
        this.socketServer = new McpSocketServer(tokens, handler);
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
        if (!httpServer.isRunning()) {
            try {
                httpServer.start();
            } catch (IOException ex) {
                LOG.log(Level.SEVERE, "Failed to start MCP server", ex);
                return null;
            }
        }
        return httpServer.getUrl();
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
        socketServer.stop();
        tokens.clear();
    }

    public McpToolRegistry getRegistry() {
        return registry;
    }
}
