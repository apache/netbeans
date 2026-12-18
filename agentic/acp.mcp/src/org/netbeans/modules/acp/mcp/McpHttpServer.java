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

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.netbeans.modules.acp.mcp.spi.McpCallContext;
import org.netbeans.modules.acp.mcp.spi.McpToolRegistry;

/**
 * MCP over HTTP POST on {@code 127.0.0.1}: checks the bearer token and the
 * {@code Host} and {@code Origin} headers, then passes the body to the
 * {@link McpMessageHandler}.
 */
public final class McpHttpServer {

    private static final Logger LOG = Logger.getLogger(McpHttpServer.class.getName());
    private static final Set<String> ALLOWED_ORIGINS = Set.of(
            "http://127.0.0.1", "http://localhost");

    private final McpSessionTokens tokens;
    private final boolean ownsTokens;
    private final McpMessageHandler handler;
    private HttpServer server;
    private ExecutorService executor;
    private int port;

    public McpHttpServer(McpToolRegistry registry) {
        this(new McpSessionTokens(registry), true, new McpMessageHandler(registry));
    }

    /** A server whose tokens are shared with other transports: it never clears them. */
    McpHttpServer(McpSessionTokens tokens, McpMessageHandler handler) {
        this(tokens, false, handler);
    }

    private McpHttpServer(McpSessionTokens tokens, boolean ownsTokens, McpMessageHandler handler) {
        this.tokens = tokens;
        this.ownsTokens = ownsTokens;
        this.handler = handler;
    }

    public String createSessionToken(Set<String> enabledTools) {
        return tokens.create(enabledTools);
    }

    public void removeSessionToken(String token) {
        tokens.remove(token);
    }

    public synchronized void start() throws IOException {
        if (server != null) {
            return;
        }
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/mcp", new McpHandler());
        executor = Executors.newFixedThreadPool(4, r -> {
            Thread t = new Thread(r, "MCP-Server-Worker");
            t.setDaemon(true);
            return t;
        });
        server.setExecutor(executor);
        server.start();
        port = server.getAddress().getPort();
        LOG.log(Level.INFO, "MCP server started on 127.0.0.1:{0}", port);
    }

    public synchronized void stop() {
        if (server != null) {
            server.stop(1);
            server = null;
            if (executor != null) {
                executor.shutdown();
                try {
                    if (!executor.awaitTermination(5, TimeUnit.SECONDS)) {
                        executor.shutdownNow();
                    }
                } catch (InterruptedException ex) {
                    executor.shutdownNow();
                    Thread.currentThread().interrupt();
                }
                executor = null;
            }
            port = 0;
            if (ownsTokens) {
                tokens.clear();
            }
            LOG.info("MCP server stopped");
        }
    }

    public synchronized int getPort() {
        return port;
    }

    public synchronized String getUrl() {
        return "http://127.0.0.1:" + port + "/mcp";
    }

    public synchronized boolean isRunning() {
        return server != null;
    }

    private class McpHandler implements HttpHandler {

        @Override
        public void handle(HttpExchange exchange) throws IOException {
            if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendError(exchange, 405, "Method not allowed");
                return;
            }
            McpCallContext context = validateRequest(exchange);
            if (context == null) {
                return;
            }
            byte[] body;
            try (InputStream is = exchange.getRequestBody()) {
                body = is.readAllBytes();
            }
            String response = handler.handle(new String(body, StandardCharsets.UTF_8), context);
            if (response == null) {
                exchange.sendResponseHeaders(202, -1);
                exchange.close();
                return;
            }
            byte[] responseBytes = response.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, responseBytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(responseBytes);
            }
        }

        /**
         * @return the session's enabled tools set, or {@code null} if the request was rejected
         */
        private McpCallContext validateRequest(HttpExchange exchange) throws IOException {
            String auth = exchange.getRequestHeaders().getFirst("Authorization");
            if (auth == null || !auth.startsWith("Bearer ")) {
                sendError(exchange, 401, "Unauthorized");
                return null;
            }
            McpCallContext context = tokens.contextOf(auth.substring("Bearer ".length()));
            if (context == null) {
                sendError(exchange, 401, "Unauthorized");
                return null;
            }
            String host = exchange.getRequestHeaders().getFirst("Host");
            if (host != null) {
                String hostOnly = host.contains(":") ? host.substring(0, host.indexOf(':')) : host;
                if (!"127.0.0.1".equals(hostOnly) && !"localhost".equals(hostOnly)) {
                    LOG.log(Level.WARNING, "MCP request rejected: unexpected Host header: {0}", host);
                    sendError(exchange, 403, "Forbidden");
                    return null;
                }
            }
            String origin = exchange.getRequestHeaders().getFirst("Origin");
            if (origin != null) {
                boolean allowed = ALLOWED_ORIGINS.stream()
                        .anyMatch(o -> origin.equals(o) || origin.startsWith(o + ":"));
                if (!allowed) {
                    LOG.log(Level.WARNING, "MCP request rejected: unexpected Origin header: {0}", origin);
                    sendError(exchange, 403, "Forbidden");
                    return null;
                }
            }
            String contentType = exchange.getRequestHeaders().getFirst("Content-Type");
            if (contentType == null || !contentType.startsWith("application/json")) {
                sendError(exchange, 415, "Unsupported Media Type");
                return null;
            }
            return context;
        }

        private void sendError(HttpExchange exchange, int statusCode, String message) throws IOException {
            byte[] responseBytes = message.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(statusCode, responseBytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(responseBytes);
            }
        }
    }
}
