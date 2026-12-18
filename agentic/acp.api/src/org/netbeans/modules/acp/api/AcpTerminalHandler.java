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

import com.agentclientprotocol.sdk.spec.AcpSchema;
import com.agentclientprotocol.sdk.error.AcpErrorCodes;
import com.agentclientprotocol.sdk.error.AcpProtocolException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Implements the ACP terminal capability by delegating to OS processes via
 * {@link ProcessBuilder}. Each {@code createTerminal} call spawns a subprocess;
 * subsequent calls read its accumulated output, wait for exit, kill, or
 * release it.
 * <p>
 * One instance is kept per {@link AcpConnection} and released when the
 * connection closes.
 */
public final class AcpTerminalHandler {

    private static final Logger LOG = Logger.getLogger(AcpTerminalHandler.class.getName());
    private static final int MAX_OUTPUT_CHARS = 1_000_000;
    // After exit, give the reader this long to drain output still buffered in the pipe.
    // A background child that inherits the pipe can keep it open indefinitely.
    private static final long OUTPUT_DRAIN_MILLIS = 2_000;

    private final Map<String, TerminalState> terminals = new ConcurrentHashMap<>();

    static final class TerminalState {
        final String sessionId;
        final Process process;
        final StringBuilder output = new StringBuilder();
        volatile boolean outputDone;
        boolean truncated;
        volatile boolean exited;
        volatile Integer exitCode;
        final Object lock = new Object();

        TerminalState(String sessionId, Process process) {
            this.sessionId = sessionId;
            this.process = process;
        }
    }

    /**
     * Starts a subprocess for the agent's command and returns a terminal ID
     * that can be used in subsequent calls.
     */
    public AcpSchema.CreateTerminalResponse handleCreateTerminal(AcpSchema.CreateTerminalRequest request) {
        if (request.sessionId() == null || request.sessionId().isBlank()
                || request.command() == null || request.command().isBlank()) {
            throw new AcpProtocolException(AcpErrorCodes.INVALID_PARAMS, "Terminal session and command are required");
        }
        String terminalId = UUID.randomUUID().toString();
        try {
            List<String> cmd = new ArrayList<>();
            cmd.add(request.command());
            if (request.args() != null) {
                cmd.addAll(request.args());
            }

            ProcessBuilder pb = new ProcessBuilder(cmd);
            pb.redirectErrorStream(true); // merge stderr into stdout
            if (request.cwd() != null && !request.cwd().isBlank()) {
                pb.directory(Path.of(request.cwd()).toFile());
            }
            if (request.env() != null) {
                for (AcpSchema.EnvVariable ev : request.env()) {
                    if (ev.name() != null && ev.value() != null) {
                        pb.environment().put(ev.name(), ev.value());
                    }
                }
            }

            Process process = pb.start();
            TerminalState state = new TerminalState(request.sessionId(), process);
            terminals.put(terminalId, state);

            Thread reader = new Thread(() -> readOutput(state, terminalId), "ACP-Terminal-" + terminalId);
            reader.setDaemon(true);
            reader.start();
            // Track exit separately from the output stream, which descendants may hold open.
            process.onExit().whenComplete((exitedProcess, error) -> {
                synchronized (state.lock) {
                    state.exitCode = error == null ? exitedProcess.exitValue() : null;
                    state.exited = true;
                    state.lock.notifyAll();
                }
                LOG.log(Level.FINE, "Terminal exited: id={0}, code={1}", new Object[]{terminalId, state.exitCode});
            });

            LOG.log(Level.FINE, "Terminal created: id={0}, cmd={1}", new Object[]{terminalId, cmd});
        } catch (IOException ex) {
            LOG.log(Level.WARNING, "Failed to start terminal process for id=" + terminalId, ex);
            throw new AcpProtocolException(AcpErrorCodes.INTERNAL_ERROR, "Failed to start terminal process: " + ex.getMessage());
        }
        return new AcpSchema.CreateTerminalResponse(terminalId);
    }

    /** Returns accumulated stdout+stderr and the exit status if the process has finished. */
    public AcpSchema.TerminalOutputResponse handleTerminalOutput(AcpSchema.TerminalOutputRequest request) {
        TerminalState state = findTerminal(request.sessionId(), request.terminalId());
        if (state == null) {
            LOG.log(Level.WARNING, "terminalOutput: unknown terminal {0}", request.terminalId());
            return new AcpSchema.TerminalOutputResponse("", true, null);
        }
        String output;
        boolean done;
        boolean truncated;
        AcpSchema.TerminalExitStatus exitStatus = null;
        synchronized (state.lock) {
            output = state.output.toString();
            done = state.outputDone;
            truncated = state.truncated;
            if (state.exited && state.exitCode != null) {
                exitStatus = new AcpSchema.TerminalExitStatus(state.exitCode, null);
            }
        }
        LOG.log(Level.FINE, "terminalOutput: id={0}, outputLen={1}, done={2}",
                new Object[]{request.terminalId(), output.length(), done});
        return new AcpSchema.TerminalOutputResponse(output, truncated, exitStatus);
    }

    /**
     * Blocks until the subprocess exits (or the thread is interrupted). Output
     * still held open by a background descendant does not delay the result
     * beyond a short drain period.
     */
    public AcpSchema.WaitForTerminalExitResponse handleWaitForTerminalExit(AcpSchema.WaitForTerminalExitRequest request) {
        TerminalState state = findTerminal(request.sessionId(), request.terminalId());
        if (state == null) {
            LOG.log(Level.WARNING, "waitForTerminalExit: unknown terminal {0}", request.terminalId());
            return new AcpSchema.WaitForTerminalExitResponse(-1, null);
        }
        synchronized (state.lock) {
            try {
                while (!state.exited) {
                    state.lock.wait(30_000);
                }
                long deadline = System.nanoTime() + OUTPUT_DRAIN_MILLIS * 1_000_000;
                long remaining;
                while (!state.outputDone && (remaining = deadline - System.nanoTime()) > 0) {
                    state.lock.wait(Math.max(1, remaining / 1_000_000));
                }
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                return new AcpSchema.WaitForTerminalExitResponse(-1, "interrupted"); // NOI18N
            }
        }
        LOG.log(Level.FINE, "waitForTerminalExit: id={0}, exitCode={1}",
                new Object[]{request.terminalId(), state.exitCode});
        return new AcpSchema.WaitForTerminalExitResponse(
                state.exitCode != null ? state.exitCode : -1, null);
    }

    /** Forcibly kills the subprocess. */
    public AcpSchema.KillTerminalCommandResponse handleKillTerminal(AcpSchema.KillTerminalCommandRequest request) {
        TerminalState state = findTerminal(request.sessionId(), request.terminalId());
        if (state != null) {
            destroy(state);
            LOG.log(Level.FINE, "killTerminal: id={0}", request.terminalId());
        } else {
            LOG.log(Level.WARNING, "killTerminal: unknown terminal {0}", request.terminalId());
        }
        return new AcpSchema.KillTerminalCommandResponse();
    }

    /** Kills the subprocess and removes it from the registry. */
    public AcpSchema.ReleaseTerminalResponse handleReleaseTerminal(AcpSchema.ReleaseTerminalRequest request) {
        TerminalState state = findTerminal(request.sessionId(), request.terminalId());
        if (state != null && terminals.remove(request.terminalId(), state)) {
            destroy(state);
            LOG.log(Level.FINE, "releaseTerminal: id={0}", request.terminalId());
        } else {
            LOG.log(Level.WARNING, "releaseTerminal: unknown terminal {0}", request.terminalId());
        }
        return new AcpSchema.ReleaseTerminalResponse();
    }

    private TerminalState findTerminal(String sessionId, String terminalId) {
        TerminalState state = terminalId != null ? terminals.get(terminalId) : null;
        return state != null && state.sessionId.equals(sessionId) ? state : null;
    }

    void releaseSession(String sessionId) {
        terminals.forEach((id, state) -> {
            if (state.sessionId.equals(sessionId) && terminals.remove(id, state)) {
                destroy(state);
            }
        });
    }

    /** Kills all managed terminals; called when the connection closes. */
    public void releaseAll() {
        for (Map.Entry<String, TerminalState> entry : terminals.entrySet()) {
            destroy(entry.getValue());
            LOG.log(Level.FINE, "releaseAll: killing terminal {0}", entry.getKey());
        }
        terminals.clear();
    }

    /** Kills the process and its descendants, which would otherwise outlive it. */
    private static void destroy(TerminalState state) {
        // Collect descendants first: once the parent dies they are reparented and no longer reachable.
        List<ProcessHandle> descendants = state.process.descendants().toList();
        state.process.destroyForcibly();
        descendants.forEach(ProcessHandle::destroyForcibly);
    }

    private static void readOutput(TerminalState state, String terminalId) {
        try (java.io.Reader reader = new java.io.InputStreamReader(state.process.getInputStream(), StandardCharsets.UTF_8)) {
            char[] buf = new char[4096];
            int n;
            long totalChars = 0;
            boolean truncated = false;
            while ((n = reader.read(buf)) != -1) {
                if (!truncated) {
                    synchronized (state.lock) {
                        state.output.append(buf, 0, n);
                        totalChars += n;
                        if (totalChars > MAX_OUTPUT_CHARS) {
                            state.output.append("\n[...output truncated...]"); // NOI18N
                            truncated = true;
                            state.truncated = true;
                        }
                    }
                }
            }
        } catch (IOException ex) {
            LOG.log(Level.FINE, "Terminal reader ended: id=" + terminalId, ex);
        } finally {
            synchronized (state.lock) {
                state.outputDone = true;
                state.lock.notifyAll();
            }
        }
    }
}
