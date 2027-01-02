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
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.netbeans.junit.MockServices;
import org.netbeans.junit.NbTestCase;
import org.netbeans.modules.acp.api.AcpAgentDescriptor.McpTransport;
import org.netbeans.modules.acp.mcp.spi.McpCallContext;
import org.netbeans.modules.acp.mcp.spi.McpToolProvider;
import org.netbeans.modules.acp.mcp.spi.McpToolRegistry;
import org.netbeans.modules.acp.spi.AcpMcpServerProvider;
import org.openide.modules.InstalledFileLocator;

public class McpHttpServerTest extends NbTestCase {
    private static final ObjectMapper JSON = new ObjectMapper();
    /** A header value that leaves the header out of the request. */
    private static final String NO_HEADER = "\u0000"; // NOI18N
    private McpHttpServer server;
    private McpSessionTokens tokens;
    private String token;
    private String path = McpHttpEndpoint.DEFAULT_PATH;

    public McpHttpServerTest(String name) {
        super(name);
    }

    public static class DefaultTool implements McpToolProvider {
        @Override
        public List<McpToolDefinition> getTools(McpCallContext context) {
            return List.of(new McpToolDefinition("default_tool", "default description", Map.of("type", "object")),
                    new McpToolDefinition("error_tool", "error", Map.of("type", "object")),
                    new McpToolDefinition("throw_tool", "throws", Map.of("type", "object")));
        }

        @Override
        public Map<String, Object> executeTool(String name, Map<String, Object> args, McpCallContext context)
                throws Exception {
            return switch (name) {
                case "error_tool" -> Map.of("status", "error", "message", "Git exited with code 128",
                        "exitCode", 128, "output", "fatal: ambiguous argument 'missing-revision'\n");
                case "throw_tool" -> throw new Exception("provider failed");
                default -> {
                    if (args.containsKey("reject")) {
                        throw new IllegalArgumentException();
                    }
                    yield Map.of("text", "value=" + args.get("value"));
                }
            };
        }
    }

    public static class OptionalTool implements McpToolProvider {
        @Override
        public List<McpToolDefinition> getTools(McpCallContext context) {
            return List.of(new McpToolDefinition("optional_tool", "optional", Map.of("type", "object")));
        }

        @Override
        public Map<String, Object> executeTool(String name, Map<String, Object> args, McpCallContext context) {
            return Map.of("text", "optional result");
        }

        @Override
        public boolean isEnabledByDefault() {
            return false;
        }
    }

    /** Describes and answers with the client's folders; opt-in, so it changes no default listing. */
    public static class WorkspaceTool implements McpToolProvider {
        @Override
        public List<McpToolDefinition> getTools(McpCallContext context) {
            return List.of(new McpToolDefinition("workspace_tool", "Works in " + context.workspace(),
                    Map.of("type", "object")));
        }

        @Override
        public Map<String, Object> executeTool(String name, Map<String, Object> args, McpCallContext context) {
            return Map.of("text", context.workspace() + " " + context.allowedWrites());
        }

        @Override
        public boolean isEnabledByDefault() {
            return false;
        }
    }

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        MockServices.setServices(DefaultTool.class, OptionalTool.class, WorkspaceTool.class);
        McpToolRegistry registry = McpToolRegistry.getInstance();
        registry.refresh();
        tokens = new McpSessionTokens(registry);
        server = new McpHttpServer(tokens, new McpMessageHandler(registry));
        server.start();
        token = tokens.create(null);
    }

    @Override
    protected void tearDown() throws Exception {
        try {
            server.stop();
            MockServices.setServices();
            McpToolRegistry.getInstance().refresh();
        } finally {
            super.tearDown();
        }
    }

    public void testSessionToolPoliciesAndIsolation() throws Exception {
        String empty = tokens.create(Set.of());
        String optional = tokens.create(Set.of("optional_tool"));
        assertFalse(token.equals(empty));
        JsonNode defaults = rpc(token, "tools/list", null).path("result").path("tools");
        assertEquals(3, defaults.size());
        assertEquals("default_tool", defaults.get(0).path("name").asText());
        assertEquals("default description", defaults.get(0).path("description").asText());
        assertEquals("object", defaults.get(0).path("inputSchema").path("type").asText());
        assertEquals(0, rpc(empty, "tools/list", null).path("result").path("tools").size());
        assertEquals("optional_tool", rpc(optional, "tools/list", null).path("result").path("tools").get(0).path("name").asText());
        assertEquals(-32602, rpc(token, "tools/call", "{\"name\":\"optional_tool\"}").path("error").path("code").asInt());
        assertEquals(-32602, rpc(empty, "tools/call", "{\"name\":\"default_tool\"}").path("error").path("code").asInt());
        assertEquals("optional result", rpc(optional, "tools/call", "{\"name\":\"optional_tool\"}")
                .path("result").path("content").get(0).path("text").asText());
    }

    public void testRequestValidation() throws Exception {
        String body = "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"ping\"}";
        assertEquals(405, request("GET", Map.of(), "").status());
        assertEquals(401, request("POST", Map.of("Content-Type", "application/json"), body).status());
        assertEquals(401, request("POST", Map.of("Authorization", "Basic invalid", "Content-Type", "application/json"), body).status());
        assertEquals(401, request("POST", headers("Bearer invalid", "application/json"), body).status());
        assertEquals(415, request("POST", headers("Bearer " + token, "text/plain"), body).status());
        assertEquals(415, request("POST", Map.of("Authorization", "Bearer " + token), body).status());
        assertEquals(403, request("POST", Map.of("Authorization", "Bearer " + token, "Content-Type", "application/json", "Host", "evil.example"), body).status());
        assertEquals(403, request("POST", Map.of("Authorization", "Bearer " + token, "Content-Type", "application/json", "Host", "127.0.0.1.evil.example"), body).status());
        assertEquals(403, request("POST", Map.of("Authorization", "Bearer " + token, "Content-Type", "application/json", "Origin", "http://localhost.evil.example"), body).status());
        assertEquals(403, request("POST", Map.of("Authorization", "Bearer " + token, "Content-Type", "application/json", "Origin", "https://localhost"), body).status());
        assertEquals(200, request("POST", Map.of("Authorization", "Bearer " + token, "Content-Type", "application/json", "Host", "[::1]:" + server.getPort()), body).status());
        Map<String, String> noHost = Map.of("Authorization", "Bearer " + token, "Content-Type", "application/json", "Host", NO_HEADER);
        assertEquals("HTTP/1.1 requires Host", 400, request("POST", noHost, body).status());
        assertEquals("HTTP/1.0 does not, but the DNS rebinding check needs it", 400,
                request(server.getPort(), "HTTP/1.0", "POST", noHost, body).status());
        assertEquals(200, request(server.getPort(), "HTTP/1.0", "POST", Map.of("Authorization", "Bearer " + token, "Content-Type", "application/json"), body).status());
        assertEquals(403, request("POST", Map.of("Authorization", "Bearer " + token, "Content-Type", "application/json", "Host", ""), body).status());
        assertEquals(403, request("POST", Map.of("Authorization", "Bearer " + token, "Content-Type", "application/json", "Origin", "https://evil.example"), body).status());
        assertEquals(200, request("POST", Map.of("Authorization", "Bearer " + token, "Content-Type", "application/json; charset=utf-8", "Origin", "http://localhost:8080"), body).status());
    }

    public void testTokenRevocationAndRestart() throws Exception {
        String other = tokens.create(Set.of("optional_tool"));
        tokens.remove(token);
        assertEquals(401, request("POST", headers("Bearer " + token, "application/json"), "{}").status());
        assertEquals(200, request("POST", headers("Bearer " + other, "application/json"), "{}").status());
        server.stop();
        assertFalse(server.isRunning());
        assertEquals(0, server.getPort());
        server.start();
        assertTrue(server.isRunning());
        // The tokens are the manager's, which revokes them when it stops.
        assertEquals(200, request("POST", headers("Bearer " + other, "application/json"), "{}").status());
        tokens.clear();
        assertEquals(401, request("POST", headers("Bearer " + other, "application/json"), "{}").status());
    }

    public void testDefaultEndpoint() throws Exception {
        assertEquals(McpHttpEndpoint.DEFAULT, server.getEndpoint());
        assertEquals("http://127.0.0.1:" + server.getPort() + "/mcp", server.getUrl());
    }

    public void testFixedPortAndCustomPath() throws Exception {
        server.stop();
        assertNull(server.getUrl());
        int fixed = freePort();
        server.start(new McpHttpEndpoint("127.0.0.1", fixed, "/ide/mcp/"));
        token = tokens.create(null);
        assertEquals(fixed, server.getPort());
        assertEquals("http://127.0.0.1:" + fixed + "/ide/mcp", server.getUrl());
        assertEquals(404, request("POST", headers("Bearer " + token, "application/json"), "{}").status());
        path = "/ide/mcp";
        assertTrue(rpc(token, "ping", null).path("result").isObject());
    }

    public void testFixedPortInUse() throws Exception {
        McpHttpServer other = new McpHttpServer(tokens, new McpMessageHandler(McpToolRegistry.getInstance()));
        try {
            other.start(new McpHttpEndpoint("127.0.0.1", server.getPort(), "/mcp"));
            fail("Started on a port in use");
        } catch (java.net.BindException expected) {
            assertTrue(expected.getMessage(), expected.getMessage().contains(":" + server.getPort()));
        }
        assertFalse(other.isRunning());
        assertNull(other.getUrl());
    }

    public void testManagerMovesToChangedEndpoint() throws Exception {
        McpServerManager manager = McpServerManager.getInstance();
        try {
            String url = manager.ensureHttpRunning(McpHttpEndpoint.DEFAULT);
            assertTrue(url, url.endsWith("/mcp"));
            manager.applyHttpEndpoint(McpHttpEndpoint.DEFAULT);
            assertEquals(url, manager.getHttpUrl());

            int fixed = freePort();
            manager.applyHttpEndpoint(new McpHttpEndpoint("127.0.0.1", fixed, "/moved"));
            assertEquals("http://127.0.0.1:" + fixed + "/moved", manager.getHttpUrl());
            String bearer = manager.createSession(null, null, List.of());
            path = "/moved";
            assertTrue(rpc(fixed, bearer, "ping", null).path("result").isObject());
        } finally {
            manager.stop();
        }
        assertNull(manager.getHttpUrl());
        manager.applyHttpEndpoint(McpHttpEndpoint.DEFAULT);
        assertNull("A stopped server stays stopped", manager.getHttpUrl());
    }

    public void testAllowedHosts() throws Exception {
        McpHttpEndpoint loopback = McpHttpEndpoint.DEFAULT;
        for (String host : new String[] {"127.0.0.1", "127.0.0.2", "localhost", "::1"}) {
            assertTrue(host, McpHttpServer.isAllowedHost(loopback, host));
        }
        for (String host : new String[] {"10.1.2.3", "evil.example", "127.evil.example", "", null}) {
            assertFalse(host, McpHttpServer.isAllowedHost(loopback, host));
        }
        McpHttpEndpoint lan = new McpHttpEndpoint("192.168.1.5", 0, "/mcp");
        assertTrue(McpHttpServer.isAllowedHost(lan, "192.168.1.5"));
        assertTrue(McpHttpServer.isAllowedHost(lan, "localhost"));
        assertFalse(McpHttpServer.isAllowedHost(lan, "10.1.2.3"));
        assertFalse("Never a name that DNS rebinding could point here", McpHttpServer.isAllowedHost(lan, "lan.evil.example"));
        McpHttpEndpoint ipv6 = new McpHttpEndpoint("fe80::1", 0, "/mcp");
        assertTrue("The same literal written another way", McpHttpServer.isAllowedHost(ipv6, "fe80:0:0:0:0:0:0:1"));
        assertFalse(McpHttpServer.isAllowedHost(ipv6, "fe80::2"));
    }

    private static int freePort() throws Exception {
        try (java.net.ServerSocket socket = new java.net.ServerSocket(0, 0,
                java.net.InetAddress.getByName("127.0.0.1"))) {
            return socket.getLocalPort();
        }
    }

    public void testInitializePingAndNotification() throws Exception {
        JsonNode response = rpc(token, "initialize", null);
        assertEquals("2.0", response.path("jsonrpc").asText());
        assertEquals(7, response.path("id").asInt());
        assertEquals("2025-03-26", response.path("result").path("protocolVersion").asText());
        assertEquals("netbeans-ide", response.path("result").path("serverInfo").path("name").asText());
        assertFalse(response.path("result").path("capabilities").path("tools").path("listChanged").asBoolean(true));
        assertTrue(rpc(token, "ping", null).path("result").isObject());
        Response notification = request("POST", headers("Bearer " + token, "application/json"),
                "{\"jsonrpc\":\"2.0\",\"method\":\"notifications/initialized\"}");
        assertEquals(202, notification.status());
        assertEquals("", notification.body());
    }

    public void testNotificationsAndBatches() throws Exception {
        Map<String, String> auth = headers("Bearer " + token, "application/json");
        for (String method : List.of("notifications/cancelled", "unknown")) {
            Response response = request("POST", auth,
                    "{\"jsonrpc\":\"2.0\",\"method\":\"" + method + "\"}");
            assertEquals(202, response.status());
            assertEquals("", response.body());
        }
        Response notifications = request("POST", auth,
                "[{\"jsonrpc\":\"2.0\",\"method\":\"notifications/initialized\"},"
                + "{\"jsonrpc\":\"2.0\",\"method\":\"notifications/cancelled\"}]");
        assertEquals(202, notifications.status());
        assertEquals("", notifications.body());

        Response mixed = request("POST", auth,
                "[{\"jsonrpc\":\"2.0\",\"method\":\"notifications/initialized\"},"
                + "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"ping\"},"
                + "{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"unknown\"},"
                + "42,{\"jsonrpc\":\"2.0\",\"id\":3,\"method\":\"ping\"}]");
        assertEquals(200, mixed.status());
        JsonNode results = JSON.readTree(mixed.body());
        assertEquals(4, results.size());
        assertEquals(1, results.get(0).path("id").asInt());
        assertEquals(-32601, results.get(1).path("error").path("code").asInt());
        assertEquals(-32600, results.get(2).path("error").path("code").asInt());
        assertEquals(3, results.get(3).path("id").asInt());

        assertEquals(-32600, json("[]").path("error").path("code").asInt());
        assertEquals(-32600, json("42").path("error").path("code").asInt());
        assertTrue(json("{\"jsonrpc\":\"2.0\",\"id\":null,\"method\":\"ping\"}")
                .has("result"));
        Response clientResponse = request("POST", auth,
                "{\"jsonrpc\":\"2.0\",\"id\":1,\"result\":{}}");
        assertEquals(202, clientResponse.status());
        assertEquals("", clientResponse.body());
    }

    public void testJsonRpcErrors() throws Exception {
        Response malformed = request("POST", headers("Bearer " + token, "application/json"), "{");
        assertEquals(200, malformed.status());
        assertEquals(-32700, JSON.readTree(malformed.body()).path("error").path("code").asInt());
        assertEquals(-32600, json("{\"jsonrpc\":\"2.0\",\"id\":7}").path("error").path("code").asInt());
        assertEquals(-32601, rpc(token, "unknown", null).path("error").path("code").asInt());
        assertEquals(-32602, rpc(token, "tools/call", "{}").path("error").path("code").asInt());
    }

    /** A body over the limit is refused before it is read whole, with or without its length. */
    public void testBodyLimit() throws Exception {
        java.net.URL url = java.net.URI.create(server.getUrl()).toURL();
        for (boolean chunked : new boolean[]{false, true}) {
            java.net.HttpURLConnection connection = (java.net.HttpURLConnection) url.openConnection();
            connection.setRequestMethod("POST");
            connection.setDoOutput(true);
            connection.setRequestProperty("Authorization", "Bearer " + token);
            connection.setRequestProperty("Content-Type", "application/json");
            if (chunked) {
                connection.setChunkedStreamingMode(64 * 1024);
            } else {
                connection.setFixedLengthStreamingMode(McpMessageHandler.MAX_MESSAGE_BYTES + 1L);
            }
            byte[] block = new byte[1024 * 1024];
            java.util.Arrays.fill(block, (byte) ' ');
            try (java.io.OutputStream out = connection.getOutputStream()) {
                for (int i = 0; i < McpMessageHandler.MAX_MESSAGE_BYTES / block.length; i++) {
                    out.write(block);
                }
                out.write(' ');
            } catch (java.io.IOException closedEarly) {
                // the server may answer and close before it has everything
            }
            assertEquals(chunked ? "chunked" : "fixed length", 413, connection.getResponseCode());
            connection.disconnect();
        }
        assertTrue(rpc(token, "ping", null).path("result").isObject());
    }

    /** Tool names and arguments of the wrong type are invalid parameters, not internal errors. */
    public void testToolCallParameterTypes() throws Exception {
        for (String params : new String[]{"{\"name\":42}", "{\"name\":\"\"}",
                "{\"name\":\"default_tool\",\"arguments\":\"value=x\"}",
                "{\"name\":\"default_tool\",\"arguments\":[1]}"}) {
            JsonNode error = rpc(token, "tools/call", params).path("error");
            assertEquals(params, -32602, error.path("code").asInt());
            assertFalse(params, error.path("message").asText().isEmpty());
        }
        JsonNode noMessage = rpc(token, "tools/call", "{\"name\":\"default_tool\",\"arguments\":{\"reject\":true}}")
                .path("error");
        assertEquals(-32602, noMessage.path("code").asInt());
        assertEquals("Invalid params for default_tool", noMessage.path("message").asText());
    }

    public void testToolResultsAndArguments() throws Exception {
        JsonNode success = rpc(token, "tools/call", "{\"name\":\"default_tool\",\"arguments\":{\"value\":\"hello\"}}").path("result");
        assertFalse(success.path("isError").asBoolean(true));
        assertEquals("text", success.path("content").get(0).path("type").asText());
        assertEquals("value=hello", success.path("content").get(0).path("text").asText());
        JsonNode failure = rpc(token, "tools/call", "{\"name\":\"error_tool\"}").path("result");
        assertTrue(failure.path("isError").asBoolean());
        JsonNode diagnostics = JSON.readTree(failure.path("content").get(0).path("text").asText());
        assertEquals(128, diagnostics.path("exitCode").asInt());
        assertEquals("fatal: ambiguous argument 'missing-revision'\n", diagnostics.path("output").asText());
        JsonNode exception = rpc(token, "tools/call", "{\"name\":\"throw_tool\"}").path("result");
        assertTrue(exception.path("isError").asBoolean());
        assertTrue(exception.path("content").get(0).path("text").asText().contains("provider failed"));
    }

    /** The JDK server waits forever for a request unless told otherwise. */
    public void testRequestTimeOutByDefault() {
        assertEquals(McpHttpServer.MAX_REQUEST_TIME, System.getProperty(McpHttpServer.MAX_REQUEST_TIME_PROPERTY));
    }

    /** Locates the proxy jar at a file of the test. */
    public static class ProxyLocator extends InstalledFileLocator {
        static volatile File proxy;

        @Override
        public File locate(String relativePath, String codeNameBase, boolean localized) {
            return McpServerProviderImpl.PROXY_JAR.equals(relativePath) ? proxy : null;
        }
    }

    /** An agent asking for HTTP gets stdio while the configured port is in use, rather than no tools. */
    public void testStdioWhenHttpCannotListen() throws Exception {
        // Not the work folder: the path of a socket is limited to about 100 bytes.
        Path directory = Files.createTempDirectory("mcp"); // NOI18N
        ProxyLocator.proxy = Files.write(getWorkDir().toPath().resolve("proxy.jar"), new byte[] {1}).toFile();
        MockServices.setServices(DefaultTool.class, ProxyLocator.class);
        String formerDirectory = System.getProperty(McpSocketServer.DIR_PROPERTY);
        System.setProperty(McpSocketServer.DIR_PROPERTY, directory.toString());
        McpServerManager manager = McpServerManager.getInstance();
        try (ServerSocket busy = new ServerSocket(0, 0, InetAddress.getByName("127.0.0.1"))) {
            new McpHttpEndpoint("127.0.0.1", busy.getLocalPort(), "/mcp").store();
            List<AcpSchema.McpServer> servers = new McpServerProviderImpl().getMcpServers(
                    new AcpMcpServerProvider.McpSession(null, getWorkDir().toPath(), List.of(), McpTransport.HTTP));
            assertNull(manager.getHttpUrl());
            assertEquals(1, servers.size());
            AcpSchema.McpServerStdio stdio = (AcpSchema.McpServerStdio) servers.get(0);
            List<String> args = stdio.args();
            assertEquals(args.toString(), "--socket", args.get(args.size() - 2));
            assertTrue(args.toString(), Path.of(args.get(args.size() - 1)).startsWith(directory));
        } finally {
            manager.stop();
            McpHttpEndpoint.DEFAULT.store();
            if (formerDirectory == null) {
                System.clearProperty(McpSocketServer.DIR_PROPERTY);
            } else {
                System.setProperty(McpSocketServer.DIR_PROPERTY, formerDirectory);
            }
            try (var files = Files.walk(directory)) {
                files.sorted(Comparator.reverseOrder()).forEach(file -> file.toFile().delete());
            }
        }
    }

    public void testAcpSessionFoldersReachTheTools() throws Exception {
        Path workspace = getWorkDir().toPath().toAbsolutePath();
        Path extra = workspace.resolveSibling("extra");
        McpServerProviderImpl provider = new McpServerProviderImpl();
        try {
            List<AcpSchema.McpServer> servers = provider.getMcpServers(new AcpMcpServerProvider.McpSession(
                    Set.of("workspace_tool"), workspace, List.of(extra), McpTransport.HTTP));
            assertEquals(1, servers.size());
            AcpSchema.McpServerHttp http = (AcpSchema.McpServerHttp) servers.get(0);
            int port = URI.create(http.url()).getPort();
            String bearer = http.headers().get(0).value().substring("Bearer ".length());

            JsonNode tools = rpc(port, bearer, "tools/list", null).path("result").path("tools");
            assertEquals(1, tools.size());
            assertEquals("Works in " + workspace, tools.get(0).path("description").asText());
            assertEquals(workspace + " [" + extra + "]",
                    rpc(port, bearer, "tools/call", "{\"name\":\"workspace_tool\"}")
                            .path("result").path("content").get(0).path("text").asText());
            assertEquals(-32602, rpc(port, bearer, "tools/call", "{\"name\":\"default_tool\"}")
                    .path("error").path("code").asInt());

            provider.releaseBearerToken(bearer);
            assertEquals(401, request(port, "POST", headers("Bearer " + bearer, "application/json"), "{}").status());
        } finally {
            McpServerManager.getInstance().stop();
        }
    }

    public void testHttpTokensWorkOnAllOpenProjects() throws Exception {
        String bearer = tokens.create(Set.of("workspace_tool"));
        assertEquals("Works in null", rpc(bearer, "tools/list", null)
                .path("result").path("tools").get(0).path("description").asText());
    }

    private JsonNode rpc(String bearer, String method, String params) throws Exception {
        return rpc(server.getPort(), bearer, method, params);
    }

    private JsonNode rpc(int port, String bearer, String method, String params) throws Exception {
        String request = "{\"jsonrpc\":\"2.0\",\"id\":7,\"method\":\"" + method + "\""
                + (params == null ? "" : ",\"params\":" + params) + "}";
        Response response = request(port, "POST", headers("Bearer " + bearer, "application/json"), request);
        assertEquals(200, response.status());
        return JSON.readTree(response.body());
    }

    private JsonNode json(String body) throws Exception {
        return JSON.readTree(request("POST", headers("Bearer " + token, "application/json"), body).body());
    }

    private static Map<String, String> headers(String authorization, String contentType) {
        return Map.of("Authorization", authorization, "Content-Type", contentType);
    }

    private record Response(int status, String body) { }

    private Response request(String method, Map<String, String> headers, String body) throws Exception {
        return request(server.getPort(), method, headers, body);
    }

    private Response request(int port, String method, Map<String, String> headers, String body) throws Exception {
        return request(port, "HTTP/1.1", method, headers, body);
    }

    private Response request(int port, String version, String method, Map<String, String> headers, String body)
            throws Exception {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        StringBuilder head = new StringBuilder(method + " " + path + " " + version + "\r\n");
        if (!headers.containsKey("Host")) {
            head.append("Host: 127.0.0.1:").append(port).append("\r\n");
        }
        headers.forEach((key, value) -> {
            if (!value.equals(NO_HEADER)) {
                head.append(key).append(": ").append(value).append("\r\n");
            }
        });
        head.append("Connection: close\r\nContent-Length: ").append(bytes.length).append("\r\n\r\n");
        try (Socket socket = new Socket("127.0.0.1", port)) {
            socket.setSoTimeout(5000);
            socket.getOutputStream().write(head.toString().getBytes(StandardCharsets.US_ASCII));
            socket.getOutputStream().write(bytes);
            socket.getOutputStream().flush();
            ByteArrayOutputStream response = new ByteArrayOutputStream();
            socket.getInputStream().transferTo(response);
            String raw = response.toString(StandardCharsets.UTF_8);
            int bodyStart = raw.indexOf("\r\n\r\n");
            assertTrue("Invalid HTTP response: " + raw, bodyStart >= 0);
            int status = Integer.parseInt(raw.substring(raw.indexOf(' ') + 1, raw.indexOf(' ') + 4));
            return new Response(status, raw.substring(bodyStart + 4));
        }
    }
}
