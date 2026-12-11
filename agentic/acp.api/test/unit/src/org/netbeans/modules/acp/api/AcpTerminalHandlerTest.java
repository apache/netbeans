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
}
