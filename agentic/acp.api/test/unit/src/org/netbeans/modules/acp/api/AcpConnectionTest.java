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
package org.netbeans.modules.acp.api;

import com.agentclientprotocol.sdk.agent.AcpAgent;
import com.agentclientprotocol.sdk.agent.AcpSyncAgent;
import com.agentclientprotocol.sdk.agent.transport.StdioAcpAgentTransport;
import com.agentclientprotocol.sdk.error.AcpErrorCodes;
import com.agentclientprotocol.sdk.error.AcpProtocolException;
import com.agentclientprotocol.sdk.spec.AcpSchema;
import java.io.IOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import org.netbeans.modules.acp.spi.AcpMcpServerProvider;
import org.netbeans.junit.NbTestCase;
import org.openide.util.test.MockLookup;

public class AcpConnectionTest extends NbTestCase {

    public AcpConnectionTest(String name) {
        super(name);
    }

    private AcpAgentDescriptor createDescriptor() {
        return new AcpAgentDescriptor.Builder("test-agent",
                AcpAgentDescriptor.TransportType.STDIO)
                .command(List.of("echo", "hello"))
                .build();
    }

    public void testEnvironmentValidationAndReferences() {
        AcpConnection.validateEnvironment(Map.of("JAVA_HOME", "/opt/java", "EMPTY", ""));
        assertTrue(AcpConnection.environmentReferences(Map.of("TOKEN", "price$5")).isEmpty());
        assertEquals(List.of("PATH"), AcpConnection.environmentReferences(
                Map.of("PATH", "$JAVA_HOME/bin:$PATH")));
        assertEquals(List.of("CACHE"), AcpConnection.environmentReferences(
                Map.of("CACHE", "${HOME}/cache")));
        assertEquals(List.of("CACHE"), AcpConnection.environmentReferences(
                Map.of("CACHE", "%USERPROFILE%/cache")));
        try {
            AcpConnection.validateEnvironment(Map.of("BAD=NAME", "value"));
            fail("Invalid names must be rejected");
        } catch (IllegalArgumentException expected) {
            assertFalse(expected.getMessage().contains("value"));
        }
        try {
            AcpConnection.validateEnvironment(Map.of("TOKEN", "secret\0value"));
            fail("NUL values must be rejected");
        } catch (IllegalArgumentException expected) {
            assertFalse(expected.getMessage().contains("secret"));
        }
    }

    public void testConstructorRejectsNull() {
        try {
            new AcpConnection(null);
            fail("Expected NullPointerException");
        } catch (NullPointerException ex) {
            // expected
        }
    }

    public void testGetDescriptor() {
        AcpAgentDescriptor desc = createDescriptor();
        AcpConnection conn = new AcpConnection(desc);
        assertSame(desc, conn.getDescriptor());
    }

    public void testInitiallyNotConnected() {
        AcpConnection conn = new AcpConnection(createDescriptor());
        assertFalse(conn.isConnected());
    }

    public void testCloseOnDisconnectedIsHarmless() {
        AcpConnection conn = new AcpConnection(createDescriptor());
        conn.close();
        assertFalse(conn.isConnected());
    }

    public void testAddListenerRejectsNull() {
        AcpConnection conn = new AcpConnection(createDescriptor());
        try {
            conn.addSessionListener(null);
            fail("Expected NullPointerException");
        } catch (NullPointerException ex) {
            // expected
        }
    }

    public void testRemoveListenerAcceptsUnknown() {
        AcpConnection conn = new AcpConnection(createDescriptor());
        AcpSessionListener listener = new AcpSessionListener() {};
        conn.removeSessionListener(listener);
    }

    public void testSessionCredentialsAreRevokedWhenTheirLastOwnerGoesAway() throws Exception {
        List<String> revokedTokens = new ArrayList<>();
        AcpSchema.McpServer shared = new AcpSchema.McpServerHttp("test", "http://localhost",
                List.of(new AcpSchema.HttpHeader("Authorization", "Bearer shared")));
        AcpSchema.McpServer filtered = new AcpSchema.McpServerSse("test-sse", "http://localhost",
                List.of(new AcpSchema.HttpHeader("Authorization", "Bearer filtered")));
        AcpSchema.McpServer failed = new AcpSchema.McpServerHttp("failed", "http://localhost",
                List.of(new AcpSchema.HttpHeader("Authorization", "Bearer failed")));
        AcpSchema.McpServer stdio = new AcpSchema.McpServerStdio("test-stdio", "proxy", List.of(),
                List.of(new AcpSchema.EnvVariable("OTHER", "not-a-token"),
                        new AcpSchema.EnvVariable(AcpMcpServerProvider.STDIO_BEARER_TOKEN_ENV, "stdio")));
        List<AcpMcpServerProvider.McpSession> sessions = new ArrayList<>();
        MockLookup.setInstances(new AcpMcpServerProvider() {
            @Override
            public List<AcpSchema.McpServer> getMcpServers(McpSession session) {
                sessions.add(session);
                return List.of(shared);
            }

            @Override
            public void releaseBearerToken(String token) {
                revokedTokens.add(token);
            }
        });
        String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        AcpAgentDescriptor descriptor = new AcpAgentDescriptor.Builder("test-agent",
                AcpAgentDescriptor.TransportType.STDIO)
                .command(List.of(java, "-cp", System.getProperty("java.class.path"), TestAgent.class.getName()))
                .build();
        AcpConnection connection = new AcpConnection(descriptor);
        try {
            connection.connect();
            String cwd = getWorkDir().getAbsolutePath();
            String first = connection.newSession(cwd, List.of(), List.of(shared, filtered, stdio));
            assertEquals("given servers need no discovery", List.of(), sessions);
            String second = connection.newSession(cwd);
            assertEquals(List.of("filtered"), revokedTokens);
            assertEquals(1, sessions.size());
            assertEquals(Path.of(cwd).toRealPath(), sessions.get(0).workingDirectory());
            assertEquals(List.of(), sessions.get(0).additionalDirectories());
            assertNull(sessions.get(0).enabledTools());
            assertTerminalDenied(connection, first);
            connection.setTerminalAuthorizer(request -> {
                fail("Unknown sessions must be rejected before asking for consent");
                return true;
            });
            assertTerminalDenied(connection, "unknown");
            connection.setTerminalAuthorizer(request -> false);
            assertTerminalDenied(connection, first);

            try {
                connection.newSession(Path.of(cwd, "fail").toString(), List.of(), List.of(failed, shared));
                fail("The test agent must reject this session");
            } catch (IOException expected) {
                assertEquals(List.of("filtered", "failed"), revokedTokens);
            }
            connection.deleteSession(first);
            assertEquals(List.of("filtered", "failed", "stdio"), revokedTokens);
            connection.deleteSession(second);
            assertEquals(List.of("filtered", "failed", "stdio", "shared"), revokedTokens);
        } finally {
            connection.close();
            MockLookup.setInstances();
        }
    }

    public void testAuthenticationBeforeRetryingSession() throws Exception {
        String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        AcpAgentDescriptor descriptor = new AcpAgentDescriptor.Builder("auth-test",
                AcpAgentDescriptor.TransportType.STDIO)
                .command(List.of(java, "-cp", System.getProperty("java.class.path"), TestAgent.class.getName()))
                .build();
        AcpConnection connection = new AcpConnection(descriptor);
        try {
            connection.connect();
            for (String invalid : Arrays.asList(null, "relative")) {
                try {
                    connection.newSession(invalid);
                    fail("Session creation requires an absolute working directory");
                } catch (IOException expected) {
                    assertEquals("An absolute session working directory is required", expected.getMessage());
                }
            }
            assertEquals("login", connection.getAuthenticationMethods().get(0).id());
            String cwd = Path.of(getWorkDir().getAbsolutePath(), "auth").toString();
            try {
                connection.newSession(cwd);
                fail("Authentication should be required");
            } catch (IOException expected) {
                assertTrue(expected.getCause() instanceof com.agentclientprotocol.sdk.spec.AcpError);
                assertEquals(AcpErrorCodes.AUTHENTICATION_REQUIRED,
                        ((com.agentclientprotocol.sdk.spec.AcpError) expected.getCause()).getCode());
            }
            connection.authenticate("login");
            assertNotNull(connection.newSession(cwd));
        } finally {
            connection.close();
        }
    }

    private static void assertTerminalDenied(AcpConnection connection, String sessionId) {
        try {
            connection.createAuthorizedTerminal(new AcpSchema.CreateTerminalRequest(
                    sessionId, "test-command-must-not-launch", List.of(), null, List.of(), null));
            fail("Terminal creation must require an authorized session");
        } catch (AcpProtocolException expected) {
            assertEquals(AcpErrorCodes.REQUEST_CANCELLED, expected.getCode());
        }
    }

    public static final class TestAgent {
        public static void main(String[] args) {
            var capabilities = AcpSchema.AgentCapabilities.builder().mcpHttp()
                    .sessionCapabilities(new AcpSchema.SessionCapabilities(null, null, null, Map.of(), null, null))
                    .build();
            java.util.concurrent.atomic.AtomicBoolean authenticated = new java.util.concurrent.atomic.AtomicBoolean();
            try (var agent = AcpAgent.sync(new StdioAcpAgentTransport())
                    .initializeHandler(request -> {
                        var fs = request.clientCapabilities().fs();
                        if (fs == null || !Boolean.TRUE.equals(fs.readTextFile())
                                || !Boolean.TRUE.equals(fs.writeTextFile())) {
                            throw new AcpProtocolException(AcpErrorCodes.INVALID_PARAMS, "Missing filesystem capabilities");
                        }
                        return new AcpSchema.InitializeResponse(1, capabilities,
                                List.of(new AcpSchema.AuthMethodAgent("login", "Sign in", "Test authentication")));
                    })
                    .authenticateHandler(request -> {
                        authenticated.set(true);
                        return new AcpSchema.AuthenticateResponse();
                    })
                    .newSessionHandler(request -> {
                        if ("auth".equals(Path.of(request.cwd()).getFileName().toString()) && !authenticated.get()) {
                            throw new AcpProtocolException(AcpErrorCodes.AUTHENTICATION_REQUIRED, "Authentication required");
                        }
                        if ("fail".equals(Path.of(request.cwd()).getFileName().toString())) {
                            throw new AcpProtocolException(AcpErrorCodes.INVALID_PARAMS, "Rejected test session");
                        }
                        return AcpSchema.NewSessionResponse.withGeneratedId();
                    })
                    .promptHandler((request, context) -> {
                        String prompt = request.text();
                        if (prompt != null && prompt.startsWith("roundtrip:")) {
                            String path = prompt.substring("roundtrip:".length());
                            context.writeFile(path, context.readFile(path) + " from the client");
                        } else if (prompt != null && prompt.startsWith("create:")) {
                            context.writeFile(prompt.substring("create:".length()), "created by the client");
                        }
                        return AcpSchema.PromptResponse.endTurn();
                    })
                    .deleteSessionHandler(request -> new AcpSchema.DeleteSessionResponse())
                    .build()) {
                agent.run();
            }
        }
    }

    public void testResumeFallsBackToLoadAndReplaysConversation() throws Exception {
        String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        AcpAgentDescriptor descriptor = new AcpAgentDescriptor.Builder("load-agent",
                AcpAgentDescriptor.TransportType.STDIO)
                .command(List.of(java, "-cp", System.getProperty("java.class.path"), LoadOnlyAgent.class.getName()))
                .build();
        AcpConnection connection = new AcpConnection(descriptor);
        List<String> replay = new CopyOnWriteArrayList<>();
        connection.addSessionListener(new AcpSessionListener() {
            @Override
            public void onUserMessage(String sessionId, String text) {
                replay.add(sessionId + " user: " + text);
            }

            @Override
            public void onAgentMessage(String sessionId, String text) {
                replay.add(sessionId + " agent: " + text);
            }
        });
        try {
            connection.connect();
            assertTrue("load alone is enough to reopen a session", connection.supportsResumeSession());
            assertEquals("past-1", connection.resumeSession("past-1", getWorkDir().getAbsolutePath()));
            long deadline = System.currentTimeMillis() + 10_000;
            while (replay.size() < 2 && System.currentTimeMillis() < deadline) {
                Thread.sleep(20);
            }
            assertEquals(List.of("past-1 user: What is ACP?", "past-1 agent: A protocol."), replay);
        } finally {
            connection.close();
        }
    }

    public void testMcpToolsKeepToTheFoldersTheAgentAccepts() throws Exception {
        Path cwd = Files.createDirectories(getWorkDir().toPath().resolve("cwd")).toRealPath();
        Path extra = Files.createDirectories(getWorkDir().toPath().resolve("extra")).toRealPath();
        List<AcpMcpServerProvider.McpSession> sessions = new CopyOnWriteArrayList<>();
        MockLookup.setInstances(new AcpMcpServerProvider() {
            @Override
            public List<AcpSchema.McpServer> getMcpServers(McpSession session) {
                sessions.add(session);
                return List.of();
            }

            @Override
            public void releaseBearerToken(String token) {
            }
        });
        try {
            for (boolean supported : new boolean[]{false, true}) {
                sessions.clear();
                String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
                AcpConnection connection = new AcpConnection(new AcpAgentDescriptor.Builder("dirs-agent",
                        AcpAgentDescriptor.TransportType.STDIO)
                        .command(List.of(java, "-cp", System.getProperty("java.class.path"),
                                DirectoriesAgent.class.getName(), Boolean.toString(supported)))
                        .build());
                try {
                    assertFalse("not connected yet", connection.supportsAdditionalDirectories());
                    connection.connect();
                    assertEquals(supported, connection.supportsAdditionalDirectories());
                    String created = connection.newSession(cwd.toString(), List.of(extra.toString()));
                    assertEquals(created, connection.resumeSession(created, cwd.toString(), List.of(extra.toString())));
                    List<Path> expected = supported ? List.of(extra) : List.of();
                    assertEquals(2, sessions.size());
                    for (AcpMcpServerProvider.McpSession session : sessions) {
                        assertEquals(cwd, session.workingDirectory());
                        assertEquals("supported=" + supported, expected, session.additionalDirectories());
                    }
                } finally {
                    connection.close();
                }
            }
        } finally {
            MockLookup.setInstances();
        }
    }

    /** Takes further folders only when started with {@code true}; rejects them otherwise. */
    public static final class DirectoriesAgent {
        public static void main(String[] args) {
            boolean supported = Boolean.parseBoolean(args[0]);
            var capabilities = AcpSchema.AgentCapabilities.builder()
                    .sessionCapabilities(new AcpSchema.SessionCapabilities(null, null, Map.of(), null,
                            supported ? Map.of() : null, null))
                    .build();
            try (var agent = AcpAgent.sync(new StdioAcpAgentTransport())
                    .initializeHandler(request -> new AcpSchema.InitializeResponse(1, capabilities, List.of()))
                    .newSessionHandler(request -> {
                        checkDirectories(supported, request.additionalDirectories());
                        return AcpSchema.NewSessionResponse.withGeneratedId();
                    })
                    .resumeSessionHandler(request -> {
                        checkDirectories(supported, request.additionalDirectories());
                        return new AcpSchema.ResumeSessionResponse(null);
                    })
                    .promptHandler((request, context) -> AcpSchema.PromptResponse.endTurn())
                    .build()) {
                agent.run();
            }
        }

        private static void checkDirectories(boolean supported, List<String> directories) {
            boolean sent = directories != null && !directories.isEmpty();
            if (sent != supported) {
                throw new AcpProtocolException(AcpErrorCodes.INVALID_PARAMS,
                        "additionalDirectories sent=" + sent + ", supported=" + supported);
            }
        }
    }

    public void testEmptyIsAnInputLeftOut() {
        assertTrue(AcpConnection.isEmptyInput(null));
        assertTrue(AcpConnection.isEmptyInput(Map.of()));
        assertTrue(AcpConnection.isEmptyInput(List.of()));
        assertTrue(AcpConnection.isEmptyInput(" { } "));
        assertTrue(AcpConnection.isEmptyInput(""));
        assertFalse(AcpConnection.isEmptyInput(Map.of("command", "ls")));
        assertFalse(AcpConnection.isEmptyInput("ls"));
        assertFalse(AcpConnection.isEmptyInput(0));
    }

    public void testPermissionWithoutInputShowsTheAnnouncedOne() throws Exception {
        String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        AcpConnection connection = new AcpConnection(new AcpAgentDescriptor.Builder("permission-agent",
                AcpAgentDescriptor.TransportType.STDIO)
                .command(List.of(java, "-cp", System.getProperty("java.class.path"),
                        PermissionAgent.class.getName()))
                .build());
        List<String> shown = new CopyOnWriteArrayList<>();
        connection.setPermissionHandler(request -> {
            shown.add(request.toolCall().toolCallId() + " " + request.toolCall().rawInput());
            return new AcpSchema.RequestPermissionResponse(new AcpSchema.PermissionSelected("allow"));
        });
        try {
            connection.connect();
            String session = connection.newSession(getWorkDir().getAbsolutePath());
            connection.sendPrompt(session, "go");
            assertEquals(List.of(
                    "call-1 {command=ls -la}",
                    "call-2 {path=/tmp/x}",
                    "call-3 null",
                    "call-1 {}"), shown);
        } finally {
            connection.close();
        }
    }

    /**
     * Announces a command, then asks to run it with an empty input, as some
     * agents do; also asks for a call with its own input, for an unknown call
     * and for the command once it has finished.
     */
    public static final class PermissionAgent {
        public static void main(String[] args) {
            List<AcpSchema.PermissionOption> options = List.of(
                    new AcpSchema.PermissionOption("allow", "Allow", AcpSchema.PermissionOptionKind.ALLOW_ONCE),
                    new AcpSchema.PermissionOption("reject", "Reject", AcpSchema.PermissionOptionKind.REJECT_ONCE));
            try (var agent = AcpAgent.sync(new StdioAcpAgentTransport())
                    .initializeHandler(request -> new AcpSchema.InitializeResponse(1,
                            AcpSchema.AgentCapabilities.builder().build(), List.of()))
                    .newSessionHandler(request -> AcpSchema.NewSessionResponse.withGeneratedId())
                    .promptHandler((request, context) -> {
                        String session = context.getSessionId();
                        context.sendSessionUpdate(new AcpSchema.ToolCall("tool_call", "call-1", "Run ls", null,
                                AcpSchema.ToolKind.EXECUTE, AcpSchema.ToolCallStatus.PENDING, null, null,
                                Map.of("command", "ls -la"), null, null));
                        context.sendSessionUpdate(new AcpSchema.ToolCallUpdateNotification("tool_call_update",
                                "call-1", null, null, null, AcpSchema.ToolCallStatus.IN_PROGRESS, null, null,
                                Map.of(), null, null));
                        ask(context, session, "call-1", Map.of(), options);
                        ask(context, session, "call-2", Map.of("path", "/tmp/x"), options);
                        ask(context, session, "call-3", null, options);
                        context.sendSessionUpdate(new AcpSchema.ToolCallUpdateNotification("tool_call_update",
                                "call-1", null, null, null, AcpSchema.ToolCallStatus.COMPLETED, null, null,
                                null, null, null));
                        ask(context, session, "call-1", Map.of(), options);
                        return AcpSchema.PromptResponse.endTurn();
                    })
                    .build()) {
                agent.run();
            }
        }

        private static void ask(com.agentclientprotocol.sdk.agent.SyncPromptContext context, String session,
                String id, Object input, List<AcpSchema.PermissionOption> options) {
            context.client().requestPermission(new AcpSchema.RequestPermissionRequest(session,
                    new AcpSchema.ToolCallUpdate(id, "Run", null, AcpSchema.ToolKind.EXECUTE,
                            AcpSchema.ToolCallStatus.PENDING, null, null, input, null, null),
                    options));
        }
    }

    public void testModesAndConfigOptionsBelongToTheirSession() throws Exception {
        String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        AcpConnection connection = new AcpConnection(new AcpAgentDescriptor.Builder("config-agent",
                AcpAgentDescriptor.TransportType.STDIO)
                .command(List.of(java, "-cp", System.getProperty("java.class.path"), ConfigAgent.class.getName()))
                .build());
        Map<String, String> names = new java.util.concurrent.ConcurrentHashMap<>();
        List<String> updates = new CopyOnWriteArrayList<>();
        connection.addSessionListener(new AcpSessionListener() {
            @Override
            public void onConfigOptionsUpdate(String sessionId, List<AcpConfigOption> options) {
                updates.add(names.get(sessionId) + " " + describe(options));
            }

            @Override
            public void onModeUpdate(String sessionId, String currentModeId) {
                updates.add(names.get(sessionId) + " mode=" + currentModeId);
            }
        });
        try {
            connection.connect();
            Path a = Files.createDirectories(getWorkDir().toPath().resolve("a"));
            Path b = Files.createDirectories(getWorkDir().toPath().resolve("b"));
            String first = connection.newSession(a.toString());
            String second = connection.newSession(b.toString());
            names.put(first, "first");
            names.put(second, "second");

            assertEquals("ask", connection.getCurrentModeId(first));
            assertEquals("code", connection.getCurrentModeId(second));
            assertEquals(List.of("ask", "code", "plan"),
                    connection.getAvailableModes(first).stream().map(AcpModeInfo::id).toList());

            List<AcpConfigOption> options = connection.getConfigOptions(first);
            assertEquals("an option of an unknown type is left out", 2, options.size());
            AcpConfigOption.Select model = (AcpConfigOption.Select) options.get(0);
            assertEquals(AcpConfigOption.CATEGORY_MODEL, model.category());
            assertEquals("Fast", model.currentChoice().name());
            assertEquals(List.of("Local", "Cloud"),
                    model.choices().stream().map(AcpConfigOption.Choice::group).toList());
            assertEquals("model=fast brave=false", describe(options));
            assertEquals("model=smart brave=false", describe(connection.getConfigOptions(second)));

            connection.setConfigOption(first, "model", "smart");
            connection.setConfigOption(first, "brave", true);
            connection.setSessionMode(first, "plan");
            assertEquals("model=smart brave=true", describe(connection.getConfigOptions(first)));
            assertEquals("model=smart brave=false", describe(connection.getConfigOptions(second)));
            assertEquals("plan", connection.getCurrentModeId(first));
            assertEquals("code", connection.getCurrentModeId(second));

            // The agent changes the options of one session on its own.
            connection.sendPrompt(second, "switch");
            assertEquals("model=fast brave=true", describe(connection.getConfigOptions(second)));
            assertEquals("model=smart brave=true", describe(connection.getConfigOptions(first)));
            assertEquals(List.of("first model=smart brave=false", "first model=smart brave=true",
                    "first mode=plan", "second model=fast brave=true"), updates);

            try {
                connection.setConfigOption(first, "missing", "value");
                fail("The agent refuses an option it did not offer");
            } catch (IOException expected) {
                assertEquals("model=smart brave=true", describe(connection.getConfigOptions(first)));
            }

            connection.releaseSession(first);
            assertEquals(List.of(), connection.getConfigOptions(first));
            assertEquals(List.of(), connection.getAvailableModes(first));
            assertNull(connection.getCurrentModeId(first));
            assertEquals("code", connection.getCurrentModeId(second));
        } finally {
            connection.close();
        }
    }

    private static String describe(List<AcpConfigOption> options) {
        return String.join(" ", options.stream().map(option -> option.id() + "=" // NOI18N
                + (option instanceof AcpConfigOption.Select select ? select.currentValue()
                : String.valueOf(((AcpConfigOption.Toggle) option).currentValue()))).toList());
    }

    /** Offers modes and config options that differ between sessions, as ACP allows. */
    public static final class ConfigAgent {
        public static void main(String[] args) {
            Map<String, String> models = new java.util.concurrent.ConcurrentHashMap<>();
            Map<String, Boolean> brave = new java.util.concurrent.ConcurrentHashMap<>();
            var capabilities = AcpSchema.AgentCapabilities.builder().build();
            var modes = List.of(new AcpSchema.SessionMode("ask", "Ask", null),
                    new AcpSchema.SessionMode("code", "Code", null), new AcpSchema.SessionMode("plan", "Plan", null));
            try (var agent = AcpAgent.sync(new StdioAcpAgentTransport())
                    .initializeHandler(request -> {
                        if (!com.agentclientprotocol.sdk.capabilities.NegotiatedCapabilities
                                .fromClient(request.clientCapabilities()).supportsBooleanConfigOptions()) {
                            throw new AcpProtocolException(AcpErrorCodes.INVALID_PARAMS, "Boolean config options required");
                        }
                        return new AcpSchema.InitializeResponse(1, capabilities, List.of());
                    })
                    .newSessionHandler(request -> {
                        String id = java.util.UUID.randomUUID().toString();
                        boolean firstDirectory = "a".equals(Path.of(request.cwd()).getFileName().toString());
                        models.put(id, firstDirectory ? "fast" : "smart");
                        brave.put(id, false);
                        return new AcpSchema.NewSessionResponse(id,
                                new AcpSchema.SessionModeState(firstDirectory ? "ask" : "code", modes),
                                options(models.get(id), brave.get(id)));
                    })
                    .setSessionModeHandler(request -> new AcpSchema.SetSessionModeResponse())
                    .setSessionConfigOptionHandler(request -> {
                        switch (request.configId()) {
                            case "model" -> models.put(request.sessionId(), (String) request.value());
                            case "brave" -> brave.put(request.sessionId(), (Boolean) request.value());
                            default -> throw new AcpProtocolException(AcpErrorCodes.INVALID_PARAMS, "Unknown option");
                        }
                        return new AcpSchema.SetSessionConfigOptionResponse(
                                options(models.get(request.sessionId()), brave.get(request.sessionId())));
                    })
                    .promptHandler((request, context) -> {
                        if ("switch".equals(request.text())) {
                            context.sendSessionUpdate(new AcpSchema.ConfigOptionUpdate(options("fast", true)));
                        }
                        return AcpSchema.PromptResponse.endTurn();
                    })
                    .build()) {
                agent.run();
            }
        }

        private static List<AcpSchema.SessionConfigOption> options(String model, boolean brave) {
            return List.of(
                    AcpSchema.SessionConfigSelect.builder()
                            .id("model").name("Model").category(AcpSchema.SessionConfigOptionCategory.MODEL)
                            .currentValue(model)
                            .groups(List.of(
                                    new AcpSchema.SessionConfigSelectGroup("local", "Local",
                                            List.of(new AcpSchema.SessionConfigSelectOption("fast", "Fast"))),
                                    new AcpSchema.SessionConfigSelectGroup("cloud", "Cloud",
                                            List.of(new AcpSchema.SessionConfigSelectOption("smart", "Smart")))))
                            .build(),
                    new AcpSchema.SessionConfigBoolean("brave", "Brave", brave),
                    new AcpSchema.UnknownSessionConfigOption("slider", Map.of("id", "level", "name", "Level")));
        }
    }

    public void testFailedStartReportsWhatTheAgentPrinted() throws Exception {
        String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        AcpConnection connection = new AcpConnection(new AcpAgentDescriptor.Builder("broken-agent",
                AcpAgentDescriptor.TransportType.STDIO)
                .command(List.of(java, "-cp", System.getProperty("java.class.path"), FailingAgent.class.getName()))
                .build());
        try {
            connection.connect();
            fail("The agent exits before answering");
        } catch (IOException expected) {
            assertTrue(expected.getMessage(), expected.getMessage().startsWith("Failed to connect to agent broken-agent"));
            assertTrue(expected.getMessage(), expected.getMessage().contains("error: Invalid command format."));
        } finally {
            connection.close();
        }
    }

    public void testWebSocketUrlMustBeEncryptedUnlessLocal() throws Exception {
        for (String url : List.of("wss://agent.example.com/acp", "WSS://10.0.0.1:443", "ws://localhost:8080/acp",
                "ws://127.0.0.1:9000", "ws://127.1.2.3", "ws://[::1]:9000/acp")) {
            assertEquals(url, AcpConnection.validateWebSocketUrl(url).toString());
        }
        for (String url : List.of("ws://agent.example.com/acp", "ws://10.0.0.1:9000", "ws://[::2]:9000",
                "ws://localhost.example.com", "ws://127.0.0.1.example.com", "http://localhost:8080",
                "wss:///acp", "localhost:8080", "ws://local host", "")) {
            try {
                AcpConnection.validateWebSocketUrl(url);
                fail("Accepted " + url);
            } catch (IllegalArgumentException expected) {
                assertNotNull(expected.getMessage());
            }
        }
        AcpConnection connection = new AcpConnection(new AcpAgentDescriptor.Builder("remote",
                AcpAgentDescriptor.TransportType.WEBSOCKET).url("ws://agent.example.com/acp").build());
        try {
            connection.connect();
            fail("Connected in clear to a remote agent");
        } catch (IOException expected) {
            assertTrue(expected.getMessage(), expected.getMessage().contains("use wss://"));
        } finally {
            connection.close();
        }
    }

    public void testCloseEndsAnUnansweredHandshake() throws Exception {
        String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        AcpConnection connection = new AcpConnection(new AcpAgentDescriptor.Builder("silent-agent",
                AcpAgentDescriptor.TransportType.STDIO)
                .command(List.of(java, "-cp", System.getProperty("java.class.path"), SilentAgent.class.getName()))
                .build());
        CompletableFuture<Throwable> failure = new CompletableFuture<>();
        Thread connecting = new Thread(() -> {
            try {
                connection.connect();
                failure.complete(null);
            } catch (Throwable ex) {
                failure.complete(ex);
            }
        }, "connect silent agent");
        connecting.start();
        // The handshake is sent once the agent has started; it never answers.
        Thread.sleep(2000);
        assertFalse("The agent never answers", failure.isDone());
        long start = System.nanoTime();
        connection.close();
        long closing = TimeUnit.NANOSECONDS.toSeconds(System.nanoTime() - start);
        assertTrue("close() must not wait for connect(): " + closing + " s", closing < 15);
        Throwable ex = failure.get(20, TimeUnit.SECONDS);
        assertTrue(String.valueOf(ex), ex instanceof IOException);
        assertFalse(connection.isConnected());
    }

    /** Reads what the IDE sends and never answers, until its input ends. */
    public static final class SilentAgent {
        public static void main(String[] args) throws IOException {
            while (System.in.read() >= 0) {
                // ignore
            }
        }
    }

    /** Fails like the Copilot CLI started with "acp" instead of "--acp". */
    public static final class FailingAgent {
        public static void main(String[] args) {
            System.err.println("error: Invalid command format.");
            System.err.println("Try 'copilot --help' for more information.");
            System.exit(1);
        }
    }

    /** An agent that can load past sessions but not resume them, like the Copilot CLI. */
    public static final class LoadOnlyAgent {
        public static void main(String[] args) {
            var capabilities = AcpSchema.AgentCapabilities.builder().mcpHttp().loadSession().build();
            try (var agent = AcpAgent.sync(new StdioAcpAgentTransport())
                    .initializeHandler(request -> new AcpSchema.InitializeResponse(1, capabilities, List.of()))
                    .loadSessionHandler((AcpSchema.LoadSessionRequest request, AcpSyncAgent self) -> {
                        self.sendSessionUpdate(request.sessionId(), new AcpSchema.UserMessageChunk(
                                new AcpSchema.TextContent("What is ACP?")));
                        self.sendSessionUpdate(request.sessionId(), new AcpSchema.AgentMessageChunk(
                                new AcpSchema.TextContent("A protocol.")));
                        return new AcpSchema.LoadSessionResponse(null);
                    })
                    .newSessionHandler(request -> AcpSchema.NewSessionResponse.withGeneratedId())
                    .promptHandler((request, context) -> AcpSchema.PromptResponse.endTurn())
                    .build()) {
                agent.run();
            }
        }
    }

    public void testSendPromptWithoutConnectionThrows() {
        AcpConnection conn = new AcpConnection(createDescriptor());
        try {
            conn.sendPrompt("session-1", "hello");
            fail("Expected IllegalStateException");
        } catch (IllegalStateException ex) {
            assertTrue(ex.getMessage().contains("Not connected"));
        } catch (Exception ex) {
            fail("Unexpected exception: " + ex);
        }
    }

    public void testCancelWithoutConnectionThrows() {
        AcpConnection conn = new AcpConnection(createDescriptor());
        try {
            conn.cancel("session-1");
            fail("Expected IllegalStateException");
        } catch (IllegalStateException ex) {
            assertTrue(ex.getMessage().contains("Not connected"));
        } catch (Exception ex) {
            fail("Unexpected exception: " + ex);
        }
    }

    public void testNewSessionWithoutConnectionThrows() {
        AcpConnection conn = new AcpConnection(createDescriptor());
        try {
            conn.newSession("/tmp");
            fail("Expected IllegalStateException");
        } catch (IllegalStateException ex) {
            assertTrue(ex.getMessage().contains("Not connected"));
        } catch (Exception ex) {
            fail("Unexpected exception: " + ex);
        }
    }

    public void testSetPermissionHandler() {
        AcpConnection conn = new AcpConnection(createDescriptor());
        conn.setPermissionHandler(req -> null);
        conn.setPermissionHandler(null);
    }

    public void testMcpServersFilteredByAgentCapabilities() {
        AcpSchema.McpServer stdio = new AcpSchema.McpServerStdio("stdio", "server", List.of(), List.of());
        AcpSchema.McpServer http = new AcpSchema.McpServerHttp("http", "http://localhost", List.of());
        AcpSchema.McpServer sse = new AcpSchema.McpServerSse("sse", "http://localhost", List.of());
        List<AcpSchema.McpServer> servers = List.of(stdio, http, sse);

        assertEquals(List.of(stdio), AcpConnection.supportedMcpServers(servers, false, false));
        assertEquals(List.of(stdio, http), AcpConnection.supportedMcpServers(servers, true, false));
        assertEquals(List.of(stdio, sse), AcpConnection.supportedMcpServers(servers, false, true));
        assertEquals(servers, AcpConnection.supportedMcpServers(servers, true, true));
    }

    public void testMcpDiscoveryContinuesAfterProviderFailureAndRemovesDuplicates() {
        AcpSchema.McpServer first = new AcpSchema.McpServerHttp("first", "http://127.0.0.1/mcp", List.of());
        AcpSchema.McpServer second = new AcpSchema.McpServerStdio("second", "server", List.of(), List.of());
        AcpMcpServerProvider failing = session -> { throw new IllegalStateException("failure"); };
        AcpMcpServerProvider provider = session -> List.of(first, second);
        AcpMcpServerProvider duplicate = session -> List.of(first);
        assertEquals(List.of(first, second), AcpConnection.discoverMcpServers(
                List.of(failing, provider, duplicate), httpSession()));
    }

    public void testMcpDiscoveryPreservesDifferentCredentials() {
        AcpSchema.McpServer first = new AcpSchema.McpServerHttp("server", "http://127.0.0.1/mcp",
                List.of(new AcpSchema.HttpHeader("Authorization", "Bearer first")));
        AcpSchema.McpServer second = new AcpSchema.McpServerHttp("server", "http://127.0.0.1/mcp",
                List.of(new AcpSchema.HttpHeader("Authorization", "Bearer second")));
        assertEquals(List.of(first, second), AcpConnection.discoverMcpServers(
                List.of(session -> List.of(first), session -> List.of(second)), httpSession()));
    }

    public void testMcpTransportResolution() {
        assertEquals(AcpAgentDescriptor.McpTransport.HTTP, AcpConnection.resolveMcpTransport(
                AcpAgentDescriptor.McpTransport.AUTO, true));
        assertEquals(AcpAgentDescriptor.McpTransport.STDIO, AcpConnection.resolveMcpTransport(
                AcpAgentDescriptor.McpTransport.AUTO, false));
        assertEquals(AcpAgentDescriptor.McpTransport.STDIO, AcpConnection.resolveMcpTransport(
                AcpAgentDescriptor.McpTransport.STDIO, true));
        assertEquals(AcpAgentDescriptor.McpTransport.HTTP, AcpConnection.resolveMcpTransport(
                AcpAgentDescriptor.McpTransport.HTTP, false));
    }

    public void testMcpDiscoveryPassesTheSessionToProviders() {
        AcpSchema.McpServer http = new AcpSchema.McpServerHttp("http", "http://127.0.0.1/mcp", List.of());
        AcpSchema.McpServer stdio = new AcpSchema.McpServerStdio("stdio", "proxy", List.of(), List.of());
        AcpMcpServerProvider provider = session -> List.of(
                session.transport() == AcpAgentDescriptor.McpTransport.STDIO ? stdio : http);
        AcpMcpServerProvider.McpSession session = new AcpMcpServerProvider.McpSession(Set.of("tool"),
                Path.of("/work"), List.of(Path.of("/extra")), AcpAgentDescriptor.McpTransport.STDIO);
        List<AcpMcpServerProvider.McpSession> seen = new ArrayList<>();
        AcpMcpServerProvider recording = s -> {
            seen.add(s);
            return List.of(http);
        };
        assertEquals(List.of(stdio, http), AcpConnection.discoverMcpServers(List.of(provider, recording), session));
        assertEquals(List.of(session), seen);
        assertEquals(List.of(http), AcpConnection.discoverMcpServers(List.of(provider), httpSession()));
    }

    public void testMcpSessionNeedsAResolvedTransport() {
        try {
            new AcpMcpServerProvider.McpSession(null, Path.of("/work"), List.of(),
                    AcpAgentDescriptor.McpTransport.AUTO);
            fail("AUTO must be resolved before asking the providers");
        } catch (IllegalArgumentException expected) {
        }
        try {
            new AcpMcpServerProvider.McpSession(null, null, List.of(), AcpAgentDescriptor.McpTransport.HTTP);
            fail("A session has a working directory");
        } catch (NullPointerException expected) {
        }
    }

    private static AcpMcpServerProvider.McpSession httpSession() {
        return new AcpMcpServerProvider.McpSession(null, Path.of("/work"), List.of(),
                AcpAgentDescriptor.McpTransport.HTTP);
    }

    /** An agent writes no hook nor Git configuration: not even through a link, or in a bare repository. */
    public void testWritesStayOutOfGitDirectories() throws Exception {
        clearWorkDir();
        Path workspace = Files.createDirectory(getWorkDir().toPath().toRealPath().resolve("workspace"));
        Files.createDirectories(workspace.resolve(".git/hooks"));
        Files.writeString(workspace.resolve(".git/config"), "[core]\n");
        Path bare = Files.createDirectories(workspace.resolve("vendor/bare"));
        Files.writeString(bare.resolve("HEAD"), "ref: refs/heads/main\n");
        Files.createDirectories(bare.resolve("objects"));
        Files.createDirectories(bare.resolve("refs"));
        List<Path> roots = List.of(workspace);
        for (String refused : List.of(".git/hooks/pre-commit", ".git/config", ".git", ".GIT/config",
                "src/../.git/hooks/post-checkout", "module/.git", "vendor/bare/hooks/post-update",
                "vendor/bare/config", "vendor/bare/new/folder/file", "vendor/bare")) {
            try {
                AcpWorkspaceFiles.resolveForWrite(roots, workspace.resolve(refused));
                fail(refused);
            } catch (AccessDeniedException expected) {
                assertTrue(expected.getMessage(), expected.getMessage().contains("Git directory"));
            }
        }
        assertFalse("Nothing created", Files.exists(workspace.resolve(".GIT")));
        assertFalse(Files.exists(workspace.resolve("module")));
        assertFalse(Files.exists(bare.resolve("new")));
        try {
            Files.createSymbolicLink(workspace.resolve("hooks"), workspace.resolve(".git/hooks"));
            try {
                AcpWorkspaceFiles.resolveForWrite(roots, workspace.resolve("hooks/pre-commit"));
                fail("Through a link");
            } catch (AccessDeniedException expected) {
                assertTrue(expected.getMessage(), expected.getMessage().contains("Git directory"));
            }
        } catch (UnsupportedOperationException | IOException | SecurityException ex) {
            // Symbolic links may require privileges on Windows.
        }
        for (String allowed : List.of(".gitignore", ".gitattributes", ".github/workflows/ci.yml", "src/A.java")) {
            assertEquals(workspace.resolve(allowed), AcpWorkspaceFiles.resolveForWrite(roots, workspace.resolve(allowed)));
        }
        // Reading stays allowed.
        assertEquals(workspace.resolve(".git/config"), AcpWorkspaceFiles.resolve(roots, workspace.resolve(".git/config"), false));
    }

    public void testWorkspaceFileAccess() throws Exception {
        clearWorkDir();
        Path root = getWorkDir().toPath().toRealPath();
        Path workspace = Files.createDirectory(root.resolve("workspace"));
        Path lines = Files.writeString(workspace.resolve("lines.txt"), "one\r\ntwo\nthree");
        Path resolved = AcpWorkspaceFiles.resolve(List.of(workspace), lines, false);
        Path outside = Files.writeString(root.resolve("outside.txt"), "outside");
        try {
            AcpWorkspaceFiles.resolve(List.of(workspace), outside, false);
            fail("Only session directories are authorized");
        } catch (AccessDeniedException expected) {
            assertEquals(outside.toString(), expected.getFile());
        }
        assertEquals("two\n", AcpWorkspaceFiles.read(resolved, 2, 1));
        assertEquals("two\nthree", AcpWorkspaceFiles.read(resolved, 2, null));
        assertEquals("", AcpWorkspaceFiles.read(resolved, 5, 1));
        Path newFile = workspace.resolve("new.txt");
        Path destination = AcpWorkspaceFiles.resolve(List.of(workspace), newFile, true);
        assertNull(AcpWorkspaceFiles.write(destination, "first"));
        assertEquals("first", AcpWorkspaceFiles.write(destination, "second"));
        assertEquals("second", Files.readString(newFile));

        String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        var descriptor = new AcpAgentDescriptor.Builder("workspace-test", AcpAgentDescriptor.TransportType.STDIO)
                .command(List.of(java, "-cp", System.getProperty("java.class.path"), TestAgent.class.getName()))
                .build();
        AcpConnection connection = new AcpConnection(descriptor);
        try {
            connection.connect();
            String session = connection.newSession(workspace.toString());
            connection.sendPrompt(session, "roundtrip:" + newFile);
            assertEquals("second from the client", Files.readString(newFile));
        } finally {
            connection.close();
        }
    }

    public void testPortableWorkspaceFileAccess() throws Exception {
        clearWorkDir();
        Path root = getWorkDir().toPath().toRealPath();
        Path workspace = Files.createDirectory(root.resolve("workspace"));
        Path file = Files.writeString(workspace.resolve("file.txt"), "one\ntwo\n");
        assertEquals("two\n", AcpWorkspaceFiles.readPortable(file, 2, 1));
        assertEquals("one\ntwo\n", AcpWorkspaceFiles.writePortable(file, "updated"));
        Path created = workspace.resolve("created.txt");
        assertNull(AcpWorkspaceFiles.writePortable(created, "new"));
        assertEquals("new", Files.readString(created));
        try {
            AcpWorkspaceFiles.readPortable(workspace, 1, null);
            fail("Directories must not be read as files");
        } catch (AccessDeniedException expected) {
            // Expected.
        }
        Path link = workspace.resolve("link");
        try {
            Files.createSymbolicLink(link, file);
        } catch (UnsupportedOperationException | IOException | SecurityException ex) {
            return; // Symbolic links may require privileges on Windows.
        }
        try {
            AcpWorkspaceFiles.writePortable(link, "blocked");
            fail("Symbolic links must not be written");
        } catch (AccessDeniedException expected) {
            assertEquals("updated", Files.readString(file));
        }
        Path parentLink = root.resolve("parent-link");
        Files.createSymbolicLink(parentLink, workspace);
        try {
            AcpWorkspaceFiles.readPortable(parentLink.resolve("file.txt"), 1, null);
            fail("Symbolic link parent directories must be rejected");
        } catch (AccessDeniedException expected) {
            // Expected.
        }
    }

    /** A write replaces the file in one step, with its permissions, and leaves nothing beside it. */
    public void testWritesAreAtomic() throws Exception {
        clearWorkDir();
        Path workspace = Files.createDirectory(getWorkDir().toPath().toRealPath().resolve("workspace"));
        boolean posix = workspace.getFileSystem().supportedFileAttributeViews().contains("posix");
        for (boolean portable : new boolean[]{false, true}) {
            Path file = Files.writeString(workspace.resolve("script-" + portable + ".sh"), "old\n");
            if (posix) {
                Files.setPosixFilePermissions(file, java.nio.file.attribute.PosixFilePermissions.fromString("rwxr-x---"));
            }
            Object before = Files.readAttributes(file, java.nio.file.attribute.BasicFileAttributes.class).fileKey();
            assertEquals("old\n", portable ? AcpWorkspaceFiles.writePortable(file, "new\n")
                    : AcpWorkspaceFiles.write(file, "new\n"));
            assertEquals("new\n", Files.readString(file));
            if (before != null) {
                assertFalse("a new file replaced the old one", before.equals(
                        Files.readAttributes(file, java.nio.file.attribute.BasicFileAttributes.class).fileKey()));
            }
            if (posix) {
                assertEquals("rwxr-x---", java.nio.file.attribute.PosixFilePermissions.toString(
                        Files.getPosixFilePermissions(file)));
            }
        }
        try (var files = Files.list(workspace)) {
            assertEquals(2, files.count());
        }
    }

    /** Text over the limit is refused when read, and left out of the preview when written over. */
    public void testTextSizeLimit() throws Exception {
        clearWorkDir();
        Path workspace = Files.createDirectory(getWorkDir().toPath().toRealPath().resolve("workspace"));
        Path large = workspace.resolve("large.txt");
        try (var out = Files.newBufferedWriter(large)) {
            char[] line = new char[1023];
            java.util.Arrays.fill(line, 'x');
            for (int i = 0; i <= AcpWorkspaceFiles.MAX_TEXT_CHARS / 1024; i++) {
                out.write(line);
                out.write('\n');
            }
        }
        for (boolean portable : new boolean[]{false, true}) {
            try {
                if (portable) {
                    AcpWorkspaceFiles.readPortable(large, 1, null);
                } else {
                    AcpWorkspaceFiles.read(large, 1, null);
                }
                fail("read whole");
            } catch (AcpWorkspaceFiles.TextTooLargeException expected) {
                // Expected.
            }
        }
        assertEquals(1024 * 2, AcpWorkspaceFiles.read(large, 3, 2).length());
        assertNull("no preview of too long a text", AcpWorkspaceFiles.write(large, "small"));
        assertEquals("small", Files.readString(large));
    }

    public void testNewFileInMissingDirectories() throws Exception {
        clearWorkDir();
        Path root = getWorkDir().toPath().toRealPath();
        Path workspace = Files.createDirectory(root.resolve("workspace"));
        Path nested = workspace.resolve("src/main/java/example/Foo.java");
        Path outside = root.resolve("outside/new/Foo.java");
        try {
            AcpWorkspaceFiles.resolve(List.of(workspace), outside, true);
            fail("Directories outside the workspace must not be created");
        } catch (AccessDeniedException expected) {
            assertFalse(Files.exists(outside.getParent()));
        }
        try {
            AcpWorkspaceFiles.resolve(List.of(workspace), workspace.resolve("missing/../../outside/Foo.java"), true);
            fail("Traversal through missing directories must be rejected");
        } catch (AccessDeniedException expected) {
            assertFalse(Files.exists(workspace.resolve("missing")));
        }
        try {
            AcpWorkspaceFiles.resolve(List.of(workspace), nested, false);
            fail("Reads must not create directories");
        } catch (java.nio.file.NoSuchFileException expected) {
            assertFalse(Files.exists(nested.getParent()));
        }
        Path link = workspace.resolve("outside-link");
        boolean linkCreated = false;
        try {
            Files.createSymbolicLink(link, root);
            linkCreated = true;
        } catch (UnsupportedOperationException | IOException | SecurityException ex) {
            // Symbolic links may require privileges on Windows.
        }
        if (linkCreated) {
            try {
                AcpWorkspaceFiles.resolve(List.of(workspace), link.resolve("escaped/Foo.java"), true);
                fail("A symlink to outside the workspace must be rejected");
            } catch (AccessDeniedException expected) {
                assertFalse(Files.exists(root.resolve("escaped")));
            }
        }
        String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        var descriptor = new AcpAgentDescriptor.Builder("workspace-create-test", AcpAgentDescriptor.TransportType.STDIO)
                .command(List.of(java, "-cp", System.getProperty("java.class.path"), TestAgent.class.getName()))
                .build();
        AcpConnection connection = new AcpConnection(descriptor);
        try {
            connection.connect();
            String session = connection.newSession(workspace.toString());
            connection.sendPrompt(session, "create:" + nested);
            assertEquals("created by the client", Files.readString(nested));
        } finally {
            connection.close();
        }
    }

    public void testAutomaticApprovalIsOnlyEverOnce() {
        AcpSchema.PermissionOption always = new AcpSchema.PermissionOption(
                "always", "Always Allow", AcpSchema.PermissionOptionKind.ALLOW_ALWAYS);
        AcpSchema.PermissionOption once = new AcpSchema.PermissionOption(
                "once", "Allow", AcpSchema.PermissionOptionKind.ALLOW_ONCE);
        AcpSchema.PermissionOption reject = new AcpSchema.PermissionOption(
                "reject", "Reject", AcpSchema.PermissionOptionKind.REJECT_ONCE);
        assertSame(once, AcpConnection.findAllowOption(List.of(always, once, reject)));
        assertNull("Allowing always may outlive the session: the user decides",
                AcpConnection.findAllowOption(List.of(reject, always)));
        assertNull(AcpConnection.findAllowOption(List.of(reject)));
    }

    public void testToolCallUpdateKeepsFieldsItDoesNotCarry() {
        AcpToolCall initial = AcpConnection.buildToolCall(null, "t1", "Read Foo.java", "Read",
                AcpSchema.ToolKind.READ, AcpSchema.ToolCallStatus.PENDING, null,
                List.of(new AcpSchema.ToolCallLocation("/work/Foo.java", 3)));
        AcpToolCall updated = AcpConnection.buildToolCall(initial, "t1", null, null, null,
                AcpSchema.ToolCallStatus.COMPLETED, null, null);
        assertEquals("Read Foo.java", updated.getTitle());
        assertEquals("Read", updated.getName());
        assertEquals("read", updated.getKind());
        assertEquals(AcpToolCall.STATUS_COMPLETED, updated.getStatus());
        assertEquals(initial.getLocations(), updated.getLocations());
    }
}
