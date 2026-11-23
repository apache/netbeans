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
import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.StandardProtocolFamily;
import java.net.UnixDomainSocketAddress;
import java.nio.ByteBuffer;
import java.nio.channels.SocketChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.netbeans.junit.MockServices;
import org.netbeans.junit.NbTestCase;
import org.netbeans.modules.acp.mcp.spi.McpToolRegistry;
import org.netbeans.modules.acp.spi.AcpMcpServerProvider;

public class McpSocketServerTest extends NbTestCase {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String INITIALIZE = "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"initialize\"}";
    private static final String LIST = "{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"tools/list\"}";

    private McpSessionTokens tokens;
    private McpSocketServer server;
    private Path directory;
    private Path socket;

    public McpSocketServerTest(String name) {
        super(name);
    }

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        MockServices.setServices(McpHttpServerTest.DefaultTool.class, McpHttpServerTest.OptionalTool.class,
                McpHttpServerTest.WorkspaceTool.class);
        McpToolRegistry registry = McpToolRegistry.getInstance();
        registry.refresh();
        tokens = new McpSessionTokens(registry);
        server = new McpSocketServer(tokens, new McpMessageHandler(registry));
        // The work dir is too long for a socket path: use a short one.
        directory = Files.createTempDirectory("mcp").resolve("ide");
        socket = server.start(directory);
    }

    @Override
    protected void tearDown() throws Exception {
        try {
            server.stop();
            Files.deleteIfExists(directory);
            Files.deleteIfExists(directory.getParent());
            MockServices.setServices();
            McpToolRegistry.getInstance().refresh();
        } finally {
            super.tearDown();
        }
    }

    public void testSocketLocationAndPermissions() throws Exception {
        assertEquals(directory.resolve(ProcessHandle.current().pid() + ".sock"), socket);
        assertTrue(server.isRunning());
        assertEquals(socket, server.getSocketPath());
        if (FileSystems.getDefault().supportedFileAttributeViews().contains("posix")) {
            assertEquals("rwx------", PosixFilePermissions.toString(Files.getPosixFilePermissions(directory)));
            assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(socket)));
        }
        server.stop();
        assertFalse(server.isRunning());
        assertFalse(Files.exists(socket));
    }

    public void testStaleSocketsAreRemoved() throws Exception {
        server.stop();
        Path stale = Files.createFile(directory.resolve(deadPid() + ".sock"));
        Path other = Files.createFile(directory.resolve("notes.sock"));
        socket = server.start(directory);
        assertFalse(Files.exists(stale));
        assertTrue(Files.exists(other));
        Files.delete(other);
    }

    public void testLongDirectoryFallsBackToTemporaryFolder() throws Exception {
        server.stop();
        Path deep = directory.resolve("x".repeat(120));
        try {
            socket = server.start(deep);
            assertFalse(socket.startsWith(deep));
            assertEquals(ProcessHandle.current().pid() + ".sock", socket.getFileName().toString());
            Client client = Client.connect(socket, tokens.create(null));
            assertEquals("netbeans-ide", client.call(INITIALIZE).path("result").path("serverInfo").path("name").asText());
            client.close();
            Path folder = socket.getParent();
            server.stop();
            assertFalse(Files.exists(folder));
        } finally {
            Files.deleteIfExists(deep);
        }
    }

    public void testSessionFoldersReachTheTools() throws Exception {
        Path workspace = Path.of("/work").toAbsolutePath();
        Client client = Client.connect(socket, tokens.create(Set.of("workspace_tool"), workspace, List.of()));
        assertEquals("Works in " + workspace, client.call(LIST).path("result").path("tools").get(0)
                .path("description").asText());
        assertEquals(workspace + " []", client.call(call(2, "workspace_tool"))
                .path("result").path("content").get(0).path("text").asText());
        client.close();
    }

    public void testSessionToolsAndMessages() throws Exception {
        Client all = Client.connect(socket, tokens.create(null));
        Client optional = Client.connect(socket, tokens.create(Set.of("optional_tool")));
        assertEquals("ready", all.handshake.path("netbeansMcp").asText());
        assertEquals(McpSocketServer.VERSION, all.handshake.path("version").asText());
        assertEquals(ProcessHandle.current().pid(), all.handshake.path("pid").asLong());

        assertEquals("2025-03-26", all.call(INITIALIZE).path("result").path("protocolVersion").asText());
        assertEquals(3, all.call(LIST).path("result").path("tools").size());
        JsonNode optionalTools = optional.call(LIST).path("result").path("tools");
        assertEquals(1, optionalTools.size());
        assertEquals("optional_tool", optionalTools.get(0).path("name").asText());
        assertEquals(-32602, optional.call(call(3, "default_tool")).path("error").path("code").asInt());
        assertEquals("value=hello", all.call("{\"jsonrpc\":\"2.0\",\"id\":4,\"method\":\"tools/call\","
                + "\"params\":{\"name\":\"default_tool\",\"arguments\":{\"value\":\"hello\"}}}")
                .path("result").path("content").get(0).path("text").asText());

        // Notifications get no answer: the next line answers the ping.
        all.send("{\"jsonrpc\":\"2.0\",\"method\":\"notifications/initialized\"}");
        assertEquals(5, all.call("{\"jsonrpc\":\"2.0\",\"id\":5,\"method\":\"ping\"}").path("id").asInt());
        assertEquals(-32700, all.call("{").path("error").path("code").asInt());
        all.close();
        optional.close();
    }

    public void testRefusedHandshakes() throws Exception {
        String token = tokens.create(null);
        assertRefused("{\"netbeansMcp\":\"connect\",\"version\":\"1.0\",\"token\":\"unknown\"}",
                "unknown or revoked session token");
        assertRefused("{\"netbeansMcp\":\"connect\",\"version\":\"2.0\",\"token\":\"" + token + "\"}",
                "version mismatch");
        assertRefused("{\"netbeansMcp\":\"hello\",\"version\":\"1.0\",\"token\":\"" + token + "\"}",
                "invalid handshake");
        assertRefused("not json", "invalid handshake");
        assertRefused("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"initialize\"}", "invalid handshake");
    }

    public void testRevokedTokenEndsTheConnection() throws Exception {
        String token = tokens.create(null);
        Client client = Client.connect(socket, token);
        assertTrue(client.call(LIST).has("result"));
        tokens.remove(token);
        try {
            client.send(LIST);
        } catch (IOException closed) {
            // The revocation closed the connection first.
        }
        assertNull(client.readLine());
        client.close();
    }

    public void testAnswersInFlightAfterTheClientCloses() throws Exception {
        Client client = Client.connect(socket, tokens.create(null));
        client.send(INITIALIZE);
        client.send(LIST);
        client.channel.shutdownOutput();
        // Requests run in parallel: the answers may come in any order.
        Set<Integer> ids = Set.of(JSON.readTree(client.readLine()).path("id").asInt(),
                JSON.readTree(client.readLine()).path("id").asInt());
        assertEquals(Set.of(1, 2), ids);
        assertNull(client.readLine());
        client.close();
    }

    /** A connection with its limit of requests in flight is read no further until one is answered. */
    public void testRequestsInFlightPerConnection() throws Exception {
        MockServices.setServices(BlockingTool.class);
        McpToolRegistry.getInstance().refresh();
        server.maxInFlight = 2;
        BlockingTool.started.set(0);
        BlockingTool.release = new CountDownLatch(1);
        try (Client client = Client.connect(socket, tokens.create(Set.of("blocking_tool")))) {
            for (int id = 1; id <= 5; id++) {
                client.send("{\"jsonrpc\":\"2.0\",\"id\":" + id
                        + ",\"method\":\"tools/call\",\"params\":{\"name\":\"blocking_tool\"}}");
            }
            long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (BlockingTool.started.get() < 2 && System.nanoTime() < end) {
                Thread.sleep(10);
            }
            Thread.sleep(200); // time for more to start, which they must not
            assertEquals(2, BlockingTool.started.get());
            BlockingTool.release.countDown();
            Set<Integer> ids = new java.util.HashSet<>();
            for (int i = 0; i < 5; i++) {
                ids.add(JSON.readTree(client.readLine()).path("id").asInt());
            }
            assertEquals(Set.of(1, 2, 3, 4, 5), ids);
        } finally {
            BlockingTool.release.countDown();
        }
    }

    /** The socket is bound owner-only, with no folder left from binding it. */
    public void testBindLeavesNoStagingFolder() throws Exception {
        try (java.util.stream.Stream<Path> files = Files.list(directory)) {
            assertEquals(List.of(socket), files.toList());
        }
        Client.connect(socket, tokens.create(null)).close();
    }

    public static class BlockingTool implements org.netbeans.modules.acp.mcp.spi.McpToolProvider {
        static final java.util.concurrent.atomic.AtomicInteger started = new java.util.concurrent.atomic.AtomicInteger();
        static volatile CountDownLatch release = new CountDownLatch(0);

        @Override
        public List<McpToolDefinition> getTools(org.netbeans.modules.acp.mcp.spi.McpCallContext context) {
            return List.of(new McpToolDefinition("blocking_tool", "Waits", java.util.Map.of("type", "object")));
        }

        @Override
        public java.util.Map<String, Object> executeTool(String name, java.util.Map<String, Object> arguments,
                org.netbeans.modules.acp.mcp.spi.McpCallContext context) throws Exception {
            started.incrementAndGet();
            release.await(10, TimeUnit.SECONDS);
            return java.util.Map.of("text", "done");
        }
    }

    public void testStopClosesConnections() throws Exception {
        Client client = Client.connect(socket, tokens.create(null));
        server.stop();
        assertNull(client.readLine());
        client.close();
    }

    public void testProviderDescribesTheProxyCommand() {
        Path java = Path.of("/jdk/bin/java");
        Path proxy = Path.of("/ide/modules/ext/netbeans-mcp-proxy.jar");
        AcpSchema.McpServerStdio stdio = McpServerProviderImpl.stdioServer(java, proxy, socket, "secret");
        assertEquals(McpServerProviderImpl.SERVER_NAME, stdio.name());
        assertEquals(java.toString(), stdio.command());
        List<String> args = stdio.args();
        assertEquals(List.of("-jar", proxy.toString(), "--socket", socket.toString()),
                args.subList(args.size() - 4, args.size()));
        assertEquals(1, stdio.env().size());
        assertEquals(AcpMcpServerProvider.STDIO_BEARER_TOKEN_ENV, stdio.env().get(0).name());
        assertEquals("secret", stdio.env().get(0).value());
    }

    public void testProxyRelaysBothDirections() throws Exception {
        String token = tokens.create(null);
        Process proxy = startProxy(token, "--socket", socket.toString());
        try (OutputStream stdin = proxy.getOutputStream()) {
            stdin.write((INITIALIZE + "\n" + call(7, "default_tool") + "\n").getBytes(StandardCharsets.UTF_8));
        }
        List<JsonNode> answers = new ArrayList<>();
        try (BufferedReader stdout = new BufferedReader(new InputStreamReader(proxy.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = stdout.readLine()) != null) {
                answers.add(JSON.readTree(line));
            }
        }
        assertTrue(proxy.waitFor(30, TimeUnit.SECONDS));
        assertEquals(stderr(proxy), 0, proxy.exitValue());
        assertEquals(2, answers.size());
        JsonNode initialize = answers.get(0).path("id").asInt() == 1 ? answers.get(0) : answers.get(1);
        JsonNode call = answers.get(0).path("id").asInt() == 7 ? answers.get(0) : answers.get(1);
        assertEquals("netbeans-ide", initialize.path("result").path("serverInfo").path("name").asText());
        assertEquals("value=null", call.path("result").path("content").get(0).path("text").asText());
    }

    public void testProxyFailures() throws Exception {
        Process refused = startProxy("unknown", "--socket", socket.toString());
        refused.getOutputStream().close();
        assertTrue(refused.waitFor(30, TimeUnit.SECONDS));
        assertEquals(4, refused.exitValue());
        assertTrue(stderr(refused).contains("unknown or revoked session token"));

        Process unreachable = startProxy(tokens.create(null), "--socket", directory.resolve("missing.sock").toString());
        assertTrue(unreachable.waitFor(30, TimeUnit.SECONDS));
        assertEquals(3, unreachable.exitValue());
        assertTrue(stderr(unreachable).contains("cannot reach NetBeans"));

        Process noToken = startProxy(null, "--socket", socket.toString());
        assertTrue(noToken.waitFor(30, TimeUnit.SECONDS));
        assertEquals(2, noToken.exitValue());
    }

    public void testProxyEndsWhenTheIdeGoesAway() throws Exception {
        Process proxy = startProxy(tokens.create(null), "--socket", socket.toString());
        try (BufferedReader stdout = new BufferedReader(new InputStreamReader(proxy.getInputStream(), StandardCharsets.UTF_8))) {
            proxy.getOutputStream().write((LIST + "\n").getBytes(StandardCharsets.UTF_8));
            proxy.getOutputStream().flush();
            assertEquals(2, JSON.readTree(stdout.readLine()).path("id").asInt());
            server.stop();
            assertTrue("The proxy must exit once the IDE closed the socket", proxy.waitFor(30, TimeUnit.SECONDS));
            assertEquals(1, proxy.exitValue());
            assertTrue(stderr(proxy).contains("NetBeans closed the connection"));
        } finally {
            if (proxy.isAlive()) {
                proxy.destroyForcibly();
            }
        }
    }

    /** Revoking a session closes its idle connections at once, and only those. */
    public void testRevocationClosesIdleConnections() throws Exception {
        String revoked = tokens.create(null);
        Client first = Client.connect(socket, revoked);
        Client second = Client.connect(socket, revoked);
        Client other = Client.connect(socket, tokens.create(null));
        tokens.remove(revoked);
        assertNull(first.readLine());
        assertNull(second.readLine());
        assertTrue(other.call(LIST).has("result"));
        tokens.clear();
        assertNull(other.readLine());
        first.close();
        second.close();
        other.close();
    }

    public void testHandshakeTimeout() throws Exception {
        server.handshakeMillis = 200;
        try (SocketChannel channel = SocketChannel.open(StandardProtocolFamily.UNIX)) {
            channel.connect(UnixDomainSocketAddress.of(socket));
            long start = System.nanoTime();
            assertNull(new Client(channel).readLine());
            assertTrue(System.nanoTime() - start < TimeUnit.SECONDS.toNanos(5));
        }
        // A client in time is served past the timeout.
        Client client = Client.connect(socket, tokens.create(null));
        Thread.sleep(400);
        assertTrue(client.call(LIST).has("result"));
        client.close();
    }

    public void testConnectionLimit() throws Exception {
        server.maxConnections = 2;
        Client first = Client.connect(socket, tokens.create(null));
        Client second = Client.connect(socket, tokens.create(null));
        try (SocketChannel channel = SocketChannel.open(StandardProtocolFamily.UNIX)) {
            channel.connect(UnixDomainSocketAddress.of(socket));
            assertNull("Over the limit", new Client(channel).readLine());
        }
        first.close();
        // The server sees the close when it reads.
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (true) {
            try {
                Client.connect(socket, tokens.create(null)).close();
                break;
            } catch (IOException | RuntimeException | AssertionError ex) {
                if (System.nanoTime() > deadline) {
                    throw ex;
                }
                Thread.sleep(50);
            }
        }
        assertTrue(second.call(LIST).has("result"));
        second.close();
    }

    /** A failed channel stops the server, so that the next session starts it again. */
    public void testFailedChannelStopsTheServer() throws Exception {
        Client client = Client.connect(socket, tokens.create(null));
        server.channel().close();
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (server.isRunning() && System.nanoTime() < deadline) {
            Thread.sleep(20);
        }
        assertFalse(server.isRunning());
        assertNull(client.readLine());
        assertFalse(Files.exists(socket));
        client.close();
        socket = server.start(directory);
        Client again = Client.connect(socket, tokens.create(null));
        assertTrue(again.call(LIST).has("result"));
        again.close();
    }

    /** A folder the user chose keeps its permissions; one others may change is refused. */
    public void testChosenFolderPermissions() throws Exception {
        if (!FileSystems.getDefault().supportedFileAttributeViews().contains("posix")) {
            return;
        }
        Path parent = Files.createTempDirectory("mcp-dirs");
        try {
            Path created = parent.resolve("created");
            McpSocketServer.createOwnerOnlyDirectory(created);
            assertEquals("rwx------", PosixFilePermissions.toString(Files.getPosixFilePermissions(created)));

            Path shared = Files.createDirectory(parent.resolve("shared"));
            for (String permissions : List.of("rwxr-xr-x", "rwxrwxr-x")) {
                Files.setPosixFilePermissions(shared, PosixFilePermissions.fromString(permissions));
                McpSocketServer.createOwnerOnlyDirectory(shared);
                assertEquals(permissions, PosixFilePermissions.toString(Files.getPosixFilePermissions(shared)));
            }
            Files.setPosixFilePermissions(shared, PosixFilePermissions.fromString("rwxrwxrwx"));
            try {
                McpSocketServer.createOwnerOnlyDirectory(shared);
                fail("A folder anyone may change");
            } catch (IOException expected) {
                assertTrue(expected.getMessage(), expected.getMessage().startsWith("Other users may change"));
            }
            assertEquals("rwxrwxrwx", PosixFilePermissions.toString(Files.getPosixFilePermissions(shared)));
            Files.delete(created);
            Files.delete(shared);
        } finally {
            Files.deleteIfExists(parent);
        }
    }

    private void assertRefused(String handshake, String message) throws Exception {
        try (SocketChannel channel = SocketChannel.open(StandardProtocolFamily.UNIX)) {
            channel.connect(UnixDomainSocketAddress.of(socket));
            Client client = new Client(channel);
            client.send(handshake);
            JsonNode answer = JSON.readTree(client.readLine());
            assertEquals("error", answer.path("netbeansMcp").asText());
            assertTrue(answer.path("message").asText(), answer.path("message").asText().startsWith(message));
            assertNull(client.readLine());
        }
    }

    private static String call(int id, String tool) {
        return "{\"jsonrpc\":\"2.0\",\"id\":" + id + ",\"method\":\"tools/call\",\"params\":{\"name\":\"" + tool + "\"}}";
    }

    private static Process startProxy(String token, String... args) throws IOException {
        String jar = System.getProperty("test.proxy.jar");
        assertNotNull("test.proxy.jar must name the built proxy", jar);
        assertTrue(jar, Files.isRegularFile(Path.of(jar)));
        List<String> command = new ArrayList<>(List.of(
                Path.of(System.getProperty("java.home"), "bin", "java").toString(), "-jar", jar));
        command.addAll(List.of(args));
        ProcessBuilder builder = new ProcessBuilder(command);
        builder.environment().remove(AcpMcpServerProvider.STDIO_BEARER_TOKEN_ENV);
        if (token != null) {
            builder.environment().put(AcpMcpServerProvider.STDIO_BEARER_TOKEN_ENV, token);
        }
        return builder.start();
    }

    private static String stderr(Process process) throws IOException {
        return new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
    }

    private static long deadPid() {
        long pid = 999_999_999L;
        while (ProcessHandle.of(pid).isPresent()) {
            pid--;
        }
        return pid;
    }

    /** A client speaking the socket protocol, as the proxy does. */
    private static final class Client implements AutoCloseable {

        final SocketChannel channel;
        JsonNode handshake;
        private final ByteBuffer buffer = ByteBuffer.allocate(8192).flip();

        Client(SocketChannel channel) {
            this.channel = channel;
        }

        static Client connect(Path socket, String token) throws IOException {
            SocketChannel channel = SocketChannel.open(StandardProtocolFamily.UNIX);
            channel.connect(UnixDomainSocketAddress.of(socket));
            Client client = new Client(channel);
            client.send("{\"netbeansMcp\":\"connect\",\"version\":\"" + McpSocketServer.VERSION
                    + "\",\"token\":\"" + token + "\"}");
            client.handshake = JSON.readTree(client.readLine());
            assertEquals(client.handshake.toString(), "ready", client.handshake.path("netbeansMcp").asText());
            return client;
        }

        void send(String line) throws IOException {
            ByteBuffer out = ByteBuffer.wrap((line + "\n").getBytes(StandardCharsets.UTF_8));
            while (out.hasRemaining()) {
                channel.write(out);
            }
        }

        JsonNode call(String request) throws IOException {
            send(request);
            return JSON.readTree(readLine());
        }

        /** @return the next line, or {@code null} once the server closed the connection */
        String readLine() throws IOException {
            ByteArrayOutputStream line = new ByteArrayOutputStream();
            while (true) {
                while (buffer.hasRemaining()) {
                    byte b = buffer.get();
                    if (b == '\n') {
                        return line.toString(StandardCharsets.UTF_8);
                    }
                    line.write(b);
                }
                buffer.clear();
                int read;
                try {
                    read = channel.read(buffer);
                } catch (IOException ex) {
                    read = -1;
                }
                buffer.flip();
                if (read < 0) {
                    return line.size() == 0 ? null : line.toString(StandardCharsets.UTF_8);
                }
            }
        }

        @Override
        public void close() throws IOException {
            channel.close();
        }
    }
}
