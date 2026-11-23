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
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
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
 * connection closes. The connection asks the user before each command, and
 * confines its working directory to the session's folders.
 */
final class AcpTerminalHandler {

    private static final Logger LOG = Logger.getLogger(AcpTerminalHandler.class.getName());
    /** The most output kept, in UTF-8 bytes, whatever the agent asks for: its end is kept. */
    static final long MAX_OUTPUT_BYTES = 1_000_000;
    // After exit, give the reader this long to drain output still buffered in the pipe.
    // A background child that inherits the pipe can keep it open indefinitely.
    private static final long OUTPUT_DRAIN_MILLIS = 2_000;

    private final Map<String, TerminalState> terminals = new ConcurrentHashMap<>();

    static final class TerminalState {
        final String sessionId;
        final Process process;
        final long byteLimit;
        /** The output kept, and its length in UTF-8 bytes; guarded by {@link #lock}. */
        final StringBuilder output = new StringBuilder();
        long outputBytes;
        volatile boolean outputDone;
        boolean truncated;
        volatile boolean exited;
        volatile Integer exitCode;
        final Object lock = new Object();

        TerminalState(String sessionId, Process process, long byteLimit) {
            this.sessionId = sessionId;
            this.process = process;
            this.byteLimit = byteLimit;
        }

        /** Keeps the last {@link #byteLimit} bytes of the output, whole characters only. */
        void trim() {
            int remove = 0;
            while (outputBytes > byteLimit && remove < output.length()) {
                char c = output.charAt(remove++);
                outputBytes -= utf8Length(c);
                if (Character.isHighSurrogate(c) && remove < output.length()
                        && Character.isLowSurrogate(output.charAt(remove))) {
                    outputBytes -= utf8Length(output.charAt(remove++));
                }
            }
            if (remove > 0) {
                output.delete(0, remove);
                truncated = true;
            }
        }
    }

    /**
     * The working directory of a command: the one the agent asks for, which
     * must be in one of the session's folders, or the first of them.
     *
     * @throws AcpProtocolException if the directory is outside the folders, or
     *         not an existing directory
     */
    static String workingDirectory(String requested, List<Path> directories) {
        if (requested == null || requested.isBlank()) {
            if (directories.isEmpty()) {
                throw new AcpProtocolException(AcpErrorCodes.INVALID_PARAMS, "The session has no folder to run in"); // NOI18N
            }
            return directories.get(0).toString();
        }
        try {
            Path path = Path.of(requested);
            if (path.isAbsolute()) {
                Path real = path.toRealPath();
                if (Files.isDirectory(real) && directories.stream().anyMatch(real::startsWith)) {
                    return real.toString();
                }
            }
        } catch (IOException | InvalidPathException ex) {
            // refused below
        }
        throw new AcpProtocolException(AcpErrorCodes.INVALID_PARAMS,
                "The working directory must be a folder of the session: " + requested); // NOI18N
    }

    /**
     * Starts a subprocess for the agent's command and returns a terminal ID
     * that can be used in subsequent calls.
     */
    AcpSchema.CreateTerminalResponse handleCreateTerminal(AcpSchema.CreateTerminalRequest request) {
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
            Long requestedLimit = request.outputByteLimit();
            long byteLimit = requestedLimit == null || requestedLimit < 0 ? MAX_OUTPUT_BYTES
                    : Math.min(requestedLimit, MAX_OUTPUT_BYTES);
            TerminalState state = new TerminalState(request.sessionId(), process, byteLimit);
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
    AcpSchema.TerminalOutputResponse handleTerminalOutput(AcpSchema.TerminalOutputRequest request) {
        TerminalState state = requireTerminal(request.sessionId(), request.terminalId());
        String output;
        boolean done;
        boolean truncated;
        AcpSchema.TerminalExitStatus exitStatus = null;
        synchronized (state.lock) {
            state.trim();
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
    AcpSchema.WaitForTerminalExitResponse handleWaitForTerminalExit(AcpSchema.WaitForTerminalExitRequest request) {
        TerminalState state = requireTerminal(request.sessionId(), request.terminalId());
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
    AcpSchema.KillTerminalCommandResponse handleKillTerminal(AcpSchema.KillTerminalCommandRequest request) {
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
    AcpSchema.ReleaseTerminalResponse handleReleaseTerminal(AcpSchema.ReleaseTerminalRequest request) {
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

    /** @throws AcpProtocolException if the session has no such terminal, or released it */
    private TerminalState requireTerminal(String sessionId, String terminalId) {
        TerminalState state = findTerminal(sessionId, terminalId);
        if (state == null) {
            throw new AcpProtocolException(AcpErrorCodes.INVALID_PARAMS, "Unknown terminal: " + terminalId); // NOI18N
        }
        return state;
    }

    void releaseSession(String sessionId) {
        terminals.forEach((id, state) -> {
            if (state.sessionId.equals(sessionId) && terminals.remove(id, state)) {
                destroy(state);
            }
        });
    }

    /** Kills all managed terminals; called when the connection closes. */
    void releaseAll() {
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

    /** The UTF-8 length of a character: a surrogate counts half of its pair's four bytes. */
    private static int utf8Length(char c) {
        if (c < 0x80) {
            return 1;
        }
        return c < 0x800 || Character.isSurrogate(c) ? 2 : 3;
    }

    private static void readOutput(TerminalState state, String terminalId) {
        try (Reader reader = new InputStreamReader(state.process.getInputStream(), StandardCharsets.UTF_8)) {
            char[] buf = new char[4096];
            int n;
            while ((n = reader.read(buf)) != -1) {
                synchronized (state.lock) {
                    state.output.append(buf, 0, n);
                    for (int i = 0; i < n; i++) {
                        state.outputBytes += utf8Length(buf[i]);
                    }
                    // Trimmed past twice the limit, so that each character is moved once on average.
                    if (state.outputBytes > 2 * state.byteLimit) {
                        state.trim();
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
