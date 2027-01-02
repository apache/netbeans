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
import java.net.BindException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.netbeans.modules.acp.mcp.spi.McpCallContext;

/**
 * MCP over HTTP POST at the host, port and path of an {@link McpHttpEndpoint},
 * by default any free port of {@code 127.0.0.1}: checks the bearer token and
 * the {@code Host} and {@code Origin} headers, which must name a loopback host
 * or the endpoint's own, against DNS rebinding, then passes the body to the
 * {@link McpMessageHandler}. Listens on one IP address, never on a wildcard
 * address such as {@code 0.0.0.0}, and never looks a name up.
 */
class McpHttpServer { // not final: the tests refuse some endpoints

    private static final Logger LOG = Logger.getLogger(McpHttpServer.class.getName());
    /** The JDK's setting, in seconds, of the time a client has to send a request. */
    static final String MAX_REQUEST_TIME_PROPERTY = "sun.net.httpserver.maxReqTime"; // NOI18N
    static final String MAX_REQUEST_TIME = "30"; // NOI18N

    static {
        // The JDK server reads a request, headers and body, on the worker threads,
        // before the handler checks the token, and by default waits for it forever:
        // on an address of the network, a client sending a few slow requests would
        // block every agent. Its only setting is for the whole JVM and is read when
        // the first server is created: no other module of the IDE runs one, and a
        // value set by the user is kept.
        if (System.getProperty(MAX_REQUEST_TIME_PROPERTY) == null) {
            System.setProperty(MAX_REQUEST_TIME_PROPERTY, MAX_REQUEST_TIME);
        }
    }

    private final McpSessionTokens tokens;
    private final McpMessageHandler handler;
    private HttpServer server;
    private ExecutorService executor;
    // Read without the lock, which start() holds while binding and stop()
    // while the requests finish: by the request handlers, and by the
    // options panel on the EDT.
    private volatile McpHttpEndpoint endpoint;
    private volatile String url;
    private volatile int port;

    /** A server whose tokens are shared with other transports: it never clears them. */
    McpHttpServer(McpSessionTokens tokens, McpMessageHandler handler) {
        this.tokens = tokens;
        this.handler = handler;
    }

    /** Starts on {@link McpHttpEndpoint#DEFAULT}: any free port of {@code 127.0.0.1}, path {@code /mcp}. */
    public synchronized void start() throws IOException {
        start(McpHttpEndpoint.DEFAULT);
    }

    /**
     * Starts on the given endpoint; does nothing if already running.
     *
     * @throws IOException if the port cannot be bound, for instance when in
     *         use, or the address is not one of the machine's
     */
    public final void start(McpHttpEndpoint endpoint) throws IOException {
        start(endpoint, endpoint.port());
    }

    /**
     * Starts on the given endpoint, on a given port; does nothing if already
     * running. The server goes on reporting the endpoint as given: an endpoint
     * on any free port started again on the port it had keeps its URL, and
     * still equals the configured endpoint.
     *
     * @param port the port to bind: the endpoint's own when it has a fixed one,
     *             otherwise any, {@link McpHttpEndpoint#ANY_PORT} for any free one
     * @throws IOException if the port cannot be bound, for instance when in
     *         use, or the address is not one of the machine's
     */
    public synchronized void start(McpHttpEndpoint endpoint, int port) throws IOException {
        if (endpoint.port() != McpHttpEndpoint.ANY_PORT && endpoint.port() != port) {
            throw new IllegalArgumentException("Port " + port + " instead of the fixed " + endpoint.port());
        }
        if (server != null) {
            return;
        }
        // An IP literal, parsed: no lookup while the locks are held, and the
        // address bound is the one in the URL given to agents.
        InetSocketAddress address = new InetSocketAddress(endpoint.address(), port);
        HttpServer created;
        try {
            created = HttpServer.create(address, 0);
        } catch (BindException ex) {
            throw (IOException) new BindException("Cannot listen on " + endpoint.urlHost() + ":"
                    + port + ": " + ex.getMessage()).initCause(ex);
        }
        ExecutorService workers = Executors.newFixedThreadPool(4, McpThreads.daemon("MCP-Server-Worker")); // NOI18N
        try {
            created.createContext(endpoint.path(), new McpHandler());
            created.setExecutor(workers);
            // Bound already: set before accepting, or a first request would find no endpoint.
            int boundPort = created.getAddress().getPort();
            this.port = boundPort;
            url = endpoint.url(boundPort);
            this.endpoint = endpoint;
            server = created;
            executor = workers;
            created.start();
        } catch (RuntimeException ex) {
            server = null;
            executor = null;
            this.endpoint = null;
            url = null;
            this.port = 0;
            created.stop(0);
            workers.shutdownNow();
            throw ex;
        }
        LOG.log(Level.INFO, "MCP server started at {0}", url);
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
            endpoint = null;
            url = null;
            LOG.info("MCP server stopped");
        }
    }

    /** Does not wait for a start or stop in progress. */
    public int getPort() {
        return port;
    }

    /**
     * Does not wait for a start or stop in progress.
     *
     * @return the URL of the running server, or {@code null} if it is not running
     */
    public String getUrl() {
        return url;
    }

    /**
     * Does not wait for a start or stop in progress.
     *
     * @return the endpoint the server was started on, or {@code null} if it is not running
     */
    public McpHttpEndpoint getEndpoint() {
        return endpoint;
    }

    public synchronized boolean isRunning() {
        return server != null;
    }

    /**
     * Whether a {@code Host} or {@code Origin} host may reach the endpoint: a
     * loopback host, or the endpoint's own host. Never another name, which DNS
     * rebinding could point at this machine.
     *
     * @param host the host, without port nor brackets
     */
    static boolean isAllowedHost(McpHttpEndpoint endpoint, String host) {
        if (host == null || host.isEmpty()) {
            return false;
        }
        if (McpHttpEndpoint.isLoopbackHost(host) || host.equalsIgnoreCase(endpoint.host())) {
            return true;
        }
        // The same IP literal, written another way, such as fe80:0:0:0:0:0:0:1 for fe80::1
        InetAddress address = McpHttpEndpoint.ipLiteral(host);
        return address != null && address.equals(McpHttpEndpoint.ipLiteral(endpoint.host()));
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
                // The length is read, not trusted: a chunked request does not give it.
                body = is.readNBytes(McpMessageHandler.MAX_MESSAGE_BYTES + 1);
            }
            if (body.length > McpMessageHandler.MAX_MESSAGE_BYTES) {
                sendError(exchange, 413, "Content Too Large");
                return;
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
            McpHttpEndpoint current = endpoint;
            if (current == null) {
                sendError(exchange, 503, "Service Unavailable");
                return null;
            }
            String host = exchange.getRequestHeaders().getFirst("Host");
            if (host == null) {
                // HTTP/1.1 requires it, and without it the check against DNS rebinding could not run.
                LOG.warning("MCP request rejected: no Host header");
                sendError(exchange, 400, "Bad Request");
                return null;
            }
            if (!isAllowedHost(current, hostOf(host))) {
                LOG.log(Level.WARNING, "MCP request rejected: unexpected Host header: {0}", host);
                sendError(exchange, 403, "Forbidden");
                return null;
            }
            String origin = exchange.getRequestHeaders().getFirst("Origin");
            if (origin != null) {
                boolean allowed = origin.startsWith("http://")
                        && isAllowedHost(current, hostOf(originAuthority(origin)));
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

        /** The {@code host:port} of an origin such as {@code http://localhost:8080}. */
        private static String originAuthority(String origin) {
            String authority = origin.substring(origin.indexOf("//") + 2);
            int slash = authority.indexOf('/');
            return slash < 0 ? authority : authority.substring(0, slash);
        }

        /**
         * The host of a {@code Host} header or origin authority, without the
         * port nor the brackets of an IPv6 literal.
         */
        private static String hostOf(String authority) {
            if (authority.startsWith("[")) {
                int end = authority.indexOf(']');
                return end < 0 ? null : authority.substring(1, end);
            }
            int colon = authority.indexOf(':');
            return colon < 0 ? authority : authority.substring(0, colon);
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
