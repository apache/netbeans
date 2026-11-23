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

import com.agentclientprotocol.sdk.error.AcpProtocolException;
import com.agentclientprotocol.sdk.spec.AcpSchema;
import java.util.List;
import org.netbeans.junit.NbTestCase;

public class AcpTerminalHandlerTest extends NbTestCase {
    public AcpTerminalHandlerTest(String name) {
        super(name);
    }

    public void testFailedLaunchReturnsError() {
        AcpTerminalHandler handler = new AcpTerminalHandler();
        try {
            handler.handleCreateTerminal(new AcpSchema.CreateTerminalRequest(
                    "session", "nonexistent-acp-terminal-command-42", List.of(), null, List.of(), null));
            fail("A failed launch must return a protocol error");
        } catch (AcpProtocolException expected) {
            // Expected.
        } finally {
            handler.releaseAll();
        }
    }

    public void testOutputReportsTruncation() {
        if (!new java.io.File("/bin/sh").canExecute()) {
            return;
        }
        AcpTerminalHandler handler = new AcpTerminalHandler();
        try {
            String id = handler.handleCreateTerminal(new AcpSchema.CreateTerminalRequest(
                    "session", "/bin/sh", List.of("-c", "yes x | head -c 1100000"), null, List.of(), null)).terminalId();
            handler.handleWaitForTerminalExit(new AcpSchema.WaitForTerminalExitRequest("session", id));
            assertTrue(handler.handleTerminalOutput(new AcpSchema.TerminalOutputRequest("session", id)).truncated());
        } finally {
            handler.releaseAll();
        }
    }

    public void testUtf8SplitAcrossWrites() {
        if (!new java.io.File("/bin/sh").canExecute()) {
            return;
        }
        AcpTerminalHandler handler = new AcpTerminalHandler();
        try {
            String id = handler.handleCreateTerminal(new AcpSchema.CreateTerminalRequest(
                    "session", "/bin/sh", List.of("-c", "printf '\\342'; sleep 0.2; printf '\\202\\254'"), null, List.of(), null)).terminalId();
            handler.handleWaitForTerminalExit(new AcpSchema.WaitForTerminalExitRequest("session", id));
            assertEquals("€", handler.handleTerminalOutput(new AcpSchema.TerminalOutputRequest("session", id)).output());
        } finally {
            handler.releaseAll();
        }
    }

    public void testExitIsReportedWhileABackgroundChildHoldsTheOutput() throws Exception {
        if (!new java.io.File("/bin/sh").canExecute()) {
            return;
        }
        AcpTerminalHandler handler = new AcpTerminalHandler();
        try {
            String id = handler.handleCreateTerminal(new AcpSchema.CreateTerminalRequest(
                    "session", "/bin/sh", List.of("-c", "sleep 60 & echo started"), null, List.of(), null)).terminalId();
            java.util.concurrent.CompletableFuture<AcpSchema.WaitForTerminalExitResponse> exit =
                    java.util.concurrent.CompletableFuture.supplyAsync(() -> handler.handleWaitForTerminalExit(
                            new AcpSchema.WaitForTerminalExitRequest("session", id)));
            assertEquals(Integer.valueOf(0), exit.get(20, java.util.concurrent.TimeUnit.SECONDS).exitCode());
            AcpSchema.TerminalOutputResponse output = handler.handleTerminalOutput(
                    new AcpSchema.TerminalOutputRequest("session", id));
            assertTrue(output.output().contains("started"));
            assertNotNull(output.exitStatus());
        } finally {
            handler.releaseAll();
        }
    }

    public void testKillAlsoStopsDescendants() throws Exception {
        if (!new java.io.File("/bin/sh").canExecute()) {
            return;
        }
        AcpTerminalHandler handler = new AcpTerminalHandler();
        try {
            String id = handler.handleCreateTerminal(new AcpSchema.CreateTerminalRequest(
                    "session", "/bin/sh", List.of("-c", "sleep 60 & wait"), null, List.of(), null)).terminalId();
            List<ProcessHandle> children = List.of();
            for (int i = 0; i < 100 && children.isEmpty(); i++) {
                children = ProcessHandle.current().descendants()
                        .filter(handle -> handle.info().command().map(command -> command.endsWith("sleep")).orElse(false))
                        .toList();
                Thread.sleep(50);
            }
            assertFalse("sleep should have started", children.isEmpty());
            handler.handleKillTerminal(new AcpSchema.KillTerminalCommandRequest("session", id));
            for (ProcessHandle child : children) {
                child.onExit().get(10, java.util.concurrent.TimeUnit.SECONDS);
                assertFalse(child.isAlive());
            }
        } finally {
            handler.releaseAll();
        }
    }

    /** The end of the output is kept, within the agent's limit, in whole characters. */
    public void testOutputKeepsItsEndWithinTheLimit() {
        if (!new java.io.File("/bin/sh").canExecute()) {
            return;
        }
        AcpTerminalHandler handler = new AcpTerminalHandler();
        try {
            String id = handler.handleCreateTerminal(new AcpSchema.CreateTerminalRequest("session", "/bin/sh",
                    List.of("-c", "i=0; while [ $i -lt 2000 ]; do printf '\\342\\202\\254'; i=$((i+1)); done; printf end"),
                    null, List.of(), 100L)).terminalId();
            handler.handleWaitForTerminalExit(new AcpSchema.WaitForTerminalExitRequest("session", id));
            AcpSchema.TerminalOutputResponse output = handler.handleTerminalOutput(
                    new AcpSchema.TerminalOutputRequest("session", id));
            assertTrue(output.truncated());
            assertTrue(output.output(), output.output().endsWith("end"));
            assertTrue(output.output(), output.output().matches("€*end"));
            assertTrue(output.output().getBytes(java.nio.charset.StandardCharsets.UTF_8).length <= 100);
            assertTrue(output.output().getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 95);
        } finally {
            handler.releaseAll();
        }
    }

    /** A terminal the session does not have is an error, not an empty output. */
    public void testUnknownTerminal() {
        AcpTerminalHandler handler = new AcpTerminalHandler();
        try {
            handler.handleTerminalOutput(new AcpSchema.TerminalOutputRequest("session", "missing"));
            fail("output");
        } catch (AcpProtocolException expected) {
            assertTrue(expected.getMessage(), expected.getMessage().contains("missing"));
        }
        try {
            handler.handleWaitForTerminalExit(new AcpSchema.WaitForTerminalExitRequest("session", "missing"));
            fail("wait");
        } catch (AcpProtocolException expected) {
            // Expected.
        }
    }

    /** A command runs in a folder of the session: the first one by default. */
    public void testWorkingDirectoryIsConfined() throws Exception {
        clearWorkDir();
        java.nio.file.Path root = java.nio.file.Files.createDirectories(getWorkDir().toPath().resolve("root")).toRealPath();
        java.nio.file.Path sub = java.nio.file.Files.createDirectories(root.resolve("sub"));
        java.nio.file.Path outside = java.nio.file.Files.createDirectories(getWorkDir().toPath().resolve("outside"));
        List<java.nio.file.Path> roots = List.of(root);
        assertEquals(root.toString(), AcpTerminalHandler.workingDirectory(null, roots));
        assertEquals(root.toString(), AcpTerminalHandler.workingDirectory(" ", roots));
        assertEquals(sub.toString(), AcpTerminalHandler.workingDirectory(sub.toString(), roots));
        assertEquals(sub.toString(), AcpTerminalHandler.workingDirectory(root + "/sub/../sub", roots));
        for (String refused : new String[]{outside.toString(), root + "/..", "sub", root + "/missing",
                root.resolve("link").toString()}) {
            if (refused.endsWith("link")) {
                try {
                    java.nio.file.Files.createSymbolicLink(root.resolve("link"), outside);
                } catch (UnsupportedOperationException | java.io.IOException ex) {
                    continue;
                }
            }
            try {
                AcpTerminalHandler.workingDirectory(refused, roots);
                fail(refused);
            } catch (AcpProtocolException expected) {
                assertEquals(com.agentclientprotocol.sdk.error.AcpErrorCodes.INVALID_PARAMS, expected.getCode());
            }
        }
    }
}
