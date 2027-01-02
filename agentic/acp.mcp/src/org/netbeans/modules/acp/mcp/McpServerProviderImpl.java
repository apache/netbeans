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

import com.agentclientprotocol.sdk.spec.AcpSchema;
import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.netbeans.modules.acp.api.AcpAgentDescriptor.McpTransport;
import org.netbeans.modules.acp.spi.AcpMcpServerProvider;
import org.netbeans.modules.acp.mcp.spi.McpToolProvider;
import org.netbeans.modules.acp.mcp.spi.McpToolRegistry;
import org.openide.modules.InstalledFileLocator;
import org.openide.util.BaseUtilities;
import org.openide.util.lookup.ServiceProvider;

@ServiceProvider(service = AcpMcpServerProvider.class)
public final class McpServerProviderImpl implements AcpMcpServerProvider {

    static final String SERVER_NAME = "netbeans-ide"; // NOI18N
    static final String PROXY_JAR = "modules/ext/netbeans-mcp-proxy.jar"; // NOI18N

    private static final Logger LOG = Logger.getLogger(McpServerProviderImpl.class.getName());
    private static final String CODE_NAME_BASE = "org.netbeans.modules.acp.mcp"; // NOI18N
    /** The proxy only relays bytes: a small heap and the client compiler start it fastest. */
    private static final List<String> PROXY_JVM_OPTIONS = List.of(
            "-XX:+UseSerialGC", "-XX:TieredStopAtLevel=1", "-Xmx64m"); // NOI18N

    @Override
    public List<AcpSchema.McpServer> getMcpServers(McpSession session) {
        McpServerManager manager = McpServerManager.getInstance();
        if (session.transport() == McpTransport.STDIO) {
            AcpSchema.McpServer server = stdioServer(manager, session);
            if (server != null) {
                return List.of(server);
            }
            LOG.log(Level.WARNING, "MCP tools cannot be offered over stdio, offering HTTP instead");
        }
        String url = manager.ensureHttpRunning();
        if (url == null) {
            // Every agent supports stdio: better than no tools while the
            // configured endpoint cannot be used, for instance a fixed port in use.
            if (session.transport() != McpTransport.STDIO) {
                AcpSchema.McpServer server = stdioServer(manager, session);
                if (server != null) {
                    LOG.log(Level.WARNING, "MCP tools cannot be offered over HTTP, offering stdio instead");
                    return List.of(server);
                }
            }
            LOG.log(Level.WARNING, "MCP server could not be started");
            return List.of();
        }
        String token = createSession(manager, session);
        LOG.log(Level.FINE, "Providing MCP server at {0}", url);
        return List.of(new AcpSchema.McpServerHttp(SERVER_NAME, url,
                List.of(new AcpSchema.HttpHeader("Authorization", "Bearer " + token)))); // NOI18N
    }

    /** The session's tools keep to its folders: the working directory and the further ones. */
    private static String createSession(McpServerManager manager, McpSession session) {
        return manager.createSession(session.enabledTools(), session.workingDirectory(),
                session.additionalDirectories());
    }

    /**
     * The agent starts the proxy jar with the IDE's own JDK; the proxy relays its
     * stdio to the socket server and authenticates with the session token. The
     * agent gets the copy of the proxy in the socket folder, so that a sandbox
     * exposing that folder runs it wherever the IDE is installed.
     *
     * @return the server, or {@code null} if the proxy or the socket is unavailable
     */
    private static AcpSchema.McpServer stdioServer(McpServerManager manager, McpSession session) {
        File proxy = InstalledFileLocator.getDefault().locate(PROXY_JAR, CODE_NAME_BASE, false);
        if (proxy == null) {
            LOG.log(Level.WARNING, "MCP proxy {0} not found", PROXY_JAR);
            return null;
        }
        Path socket = manager.ensureSocketRunning();
        if (socket == null) {
            return null;
        }
        String token = createSession(manager, session);
        LOG.log(Level.FINE, "Providing MCP server over stdio, socket {0}", socket);
        return stdioServer(javaExecutable(), installedProxy(proxy.toPath()), socket, token);
    }

    /** The copy of the proxy in the socket folder, else the installation's own. */
    private static Path installedProxy(Path proxy) {
        Path directory = McpSocketServer.defaultDirectory();
        try {
            return McpProxyJar.install(proxy, directory);
        } catch (IOException | RuntimeException ex) {
            LOG.log(Level.WARNING, "Could not copy the MCP proxy to " + directory
                    + ": a sandboxed agent may not reach " + proxy, ex);
            return proxy;
        }
    }

    static AcpSchema.McpServerStdio stdioServer(Path java, Path proxy, Path socket, String token) {
        List<String> args = new ArrayList<>(PROXY_JVM_OPTIONS);
        args.addAll(List.of("-jar", proxy.toString(), "--socket", socket.toString())); // NOI18N
        return new AcpSchema.McpServerStdio(SERVER_NAME, java.toString(), args,
                List.of(new AcpSchema.EnvVariable(STDIO_BEARER_TOKEN_ENV, token)));
    }

    private static Path javaExecutable() {
        return Path.of(System.getProperty("java.home"), "bin", // NOI18N
                BaseUtilities.isWindows() ? "java.exe" : "java"); // NOI18N
    }

    @Override
    public void releaseBearerToken(String bearerToken) {
        McpServerManager.getInstance().removeSession(bearerToken);
    }

    @Override
    public List<ToolInfo> getAvailableTools() {
        LOG.log(Level.FINE, "getAvailableTools called");
        McpToolRegistry registry = McpToolRegistry.getInstance();
        List<McpToolProvider.McpToolDefinition> tools = registry.getAllTools();
        LOG.log(Level.FINE, "getAvailableTools: registry returned {0} tools", tools.size());
        List<ToolInfo> result = new ArrayList<>(tools.size());
        for (McpToolProvider.McpToolDefinition tool : tools) {
            result.add(new ToolInfo(tool.name(), tool.description()));
        }
        return result;
    }
}
