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
import java.io.IOException;
import java.nio.file.InvalidPathException;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * The content of the files a tool call may write, taken before it runs, so
 * that the changes of an agent that reports none itself can be shown once the
 * tool completes. Thread-safe.
 */
final class AcpToolSnapshots {

    /** Finds a file of a session's folders. */
    @FunctionalInterface
    interface Files {
        Path resolve(String sessionId, String path) throws IOException;
    }

    /** Told of a file a tool call changed. */
    @FunctionalInterface
    interface Changes {
        /** @param oldContent the content before, {@code null} for a new file */
        void written(String sessionId, String path, String oldContent, String newContent);
    }

    private static final Logger LOG = Logger.getLogger(AcpToolSnapshots.class.getName());

    private final Map<String, Snapshot> byToolCall = new ConcurrentHashMap<>();
    private final Files files;

    AcpToolSnapshots(Files files) {
        this.files = Objects.requireNonNull(files);
    }

    /**
     * Takes the content of the tool call's locations, if it is of a kind that
     * may write. A file that does not exist yet is recorded too, so that its
     * creation shows; one that cannot be read, or is too large, is left out.
     */
    void take(String sessionId, String toolCallId, AcpSchema.ToolKind kind,
            List<AcpSchema.ToolCallLocation> locations) {
        if (!isWriteKind(kind)) {
            LOG.log(Level.FINE, "  snapshot skip: kind={0} is not a write kind", kind); // NOI18N
            return;
        }
        if (locations == null || locations.isEmpty()) {
            LOG.log(Level.FINE, "  snapshot skip: no locations for toolCallId={0}", toolCallId); // NOI18N
            return;
        }
        Map<String, String> contents = new HashMap<>();
        for (AcpSchema.ToolCallLocation location : locations) {
            if (location.path() != null) {
                try {
                    contents.put(location.path(), read(sessionId, location.path()));
                } catch (NoSuchFileException ex) {
                    contents.put(location.path(), null);
                } catch (IOException | InvalidPathException ex) {
                    LOG.log(Level.FINE, "Could not snapshot file: " + location.path(), ex); // NOI18N
                }
            }
        }
        if (!contents.isEmpty()) {
            byToolCall.put(toolCallId, new Snapshot(sessionId, contents));
            LOG.log(Level.FINE, "  snapshots stored for {0}: {1} file(s)", // NOI18N
                    new Object[]{toolCallId, contents.size()});
        }
    }

    boolean has(String toolCallId) {
        return byToolCall.containsKey(toolCallId);
    }

    /** Forgets the snapshot of a tool call that reported its changes, or failed. */
    void discard(String toolCallId) {
        byToolCall.remove(toolCallId);
    }

    /**
     * Reports the files that changed since the snapshot of a completed tool
     * call, and forgets it. A file that cannot be read any more is left out.
     */
    void report(String toolCallId, Changes changes) {
        Snapshot snapshot = byToolCall.remove(toolCallId);
        if (snapshot == null) {
            LOG.log(Level.FINE, "  emitDiffs skip: no snapshot taken before the tool ran"); // NOI18N
            return;
        }
        for (Map.Entry<String, String> entry : snapshot.contents().entrySet()) {
            String path = entry.getKey();
            String before = entry.getValue();
            String after;
            try {
                after = read(snapshot.sessionId(), path);
            } catch (IOException | InvalidPathException ex) {
                // A deleted file too: listeners are given the new content of a written one.
                LOG.log(Level.FINE, "Could not read file for diff: " + path, ex); // NOI18N
                continue;
            }
            if (!Objects.equals(before, after)) {
                changes.written(snapshot.sessionId(), path, before, after);
            }
        }
    }

    /** Forgets the snapshots of a session. */
    void releaseSession(String sessionId) {
        byToolCall.values().removeIf(snapshot -> snapshot.sessionId().equals(sessionId));
    }

    void clear() {
        byToolCall.clear();
    }

    private String read(String sessionId, String path) throws IOException {
        return AcpWorkspaceFiles.read(files.resolve(sessionId, path), 1, null);
    }

    /**
     * Agents classify file-modifying tools inconsistently: Claude Code sends
     * EDIT, OTHER, or even EXECUTE for writes. Any kind that could write is
     * snapshotted; only a file that actually changed is reported, so false
     * positives are harmless.
     */
    static boolean isWriteKind(AcpSchema.ToolKind kind) {
        return kind == AcpSchema.ToolKind.EDIT
                || kind == AcpSchema.ToolKind.OTHER
                || kind == AcpSchema.ToolKind.EXECUTE
                || kind == AcpSchema.ToolKind.DELETE
                || kind == AcpSchema.ToolKind.MOVE
                || kind == null;
    }

    private record Snapshot(String sessionId, Map<String, String> contents) { }
}
