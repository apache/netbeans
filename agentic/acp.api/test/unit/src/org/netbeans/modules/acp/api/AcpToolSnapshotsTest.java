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
import java.nio.file.AccessDeniedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.netbeans.junit.NbTestCase;

public class AcpToolSnapshotsTest extends NbTestCase {

    private Path root;
    private final List<String> changes = new ArrayList<>();
    private AcpToolSnapshots snapshots;

    public AcpToolSnapshotsTest(String name) {
        super(name);
    }

    @Override
    protected void setUp() throws Exception {
        clearWorkDir();
        root = getWorkDir().toPath();
        // Paths outside the session's folder are refused, as the connection does.
        snapshots = new AcpToolSnapshots((sessionId, path) -> {
            if (path.startsWith("outside")) {
                throw new AccessDeniedException(path);
            }
            return root.resolve(path);
        });
    }

    private static List<AcpSchema.ToolCallLocation> at(String... paths) {
        List<AcpSchema.ToolCallLocation> locations = new ArrayList<>();
        for (String path : paths) {
            locations.add(new AcpSchema.ToolCallLocation(path, null));
        }
        return locations;
    }

    private void report(String toolCallId) {
        snapshots.report(toolCallId, (session, path, before, after) ->
                changes.add(session + ":" + path + ":" + before + "->" + after));
    }

    public void testChangedAndCreatedFilesAreReported() throws Exception {
        Files.writeString(root.resolve("changed.txt"), "old");
        Files.writeString(root.resolve("same.txt"), "same");
        snapshots.take("s", "call", AcpSchema.ToolKind.EDIT, at("changed.txt", "same.txt", "new.txt", "outside.txt"));
        assertTrue(snapshots.has("call"));
        Files.writeString(root.resolve("changed.txt"), "new");
        Files.writeString(root.resolve("new.txt"), "created");
        report("call");
        assertEquals(List.of("s:changed.txt:old->new", "s:new.txt:null->created"), changes.stream().sorted().toList());
        assertFalse("a report forgets the snapshot", snapshots.has("call"));
        report("call");
        assertEquals(2, changes.size());
    }

    public void testDeletedFileIsNotReported() throws Exception {
        Files.writeString(root.resolve("gone.txt"), "old");
        snapshots.take("s", "call", AcpSchema.ToolKind.DELETE, at("gone.txt"));
        Files.delete(root.resolve("gone.txt"));
        report("call");
        assertEquals(List.of(), changes);
    }

    public void testOnlyKindsThatMayWrite() throws Exception {
        Files.writeString(root.resolve("a.txt"), "a");
        snapshots.take("s", "read", AcpSchema.ToolKind.READ, at("a.txt"));
        snapshots.take("s", "search", AcpSchema.ToolKind.SEARCH, at("a.txt"));
        snapshots.take("s", "nowhere", AcpSchema.ToolKind.EDIT, List.of());
        snapshots.take("s", "refused", AcpSchema.ToolKind.EDIT, at("outside.txt"));
        for (String call : List.of("read", "search", "nowhere", "refused")) {
            assertFalse(call, snapshots.has(call));
        }
        for (AcpSchema.ToolKind kind : new AcpSchema.ToolKind[]{AcpSchema.ToolKind.EDIT, AcpSchema.ToolKind.OTHER,
                AcpSchema.ToolKind.EXECUTE, AcpSchema.ToolKind.DELETE, AcpSchema.ToolKind.MOVE, null}) {
            assertTrue(String.valueOf(kind), AcpToolSnapshots.isWriteKind(kind));
        }
    }

    public void testDiscardAndRelease() throws Exception {
        Files.writeString(root.resolve("a.txt"), "a");
        snapshots.take("s1", "one", AcpSchema.ToolKind.EDIT, at("a.txt"));
        snapshots.take("s1", "two", AcpSchema.ToolKind.EDIT, at("a.txt"));
        snapshots.take("s2", "three", AcpSchema.ToolKind.EDIT, at("a.txt"));
        snapshots.discard("one");
        assertFalse(snapshots.has("one"));
        snapshots.releaseSession("s1");
        assertFalse(snapshots.has("two"));
        assertTrue("other sessions keep theirs", snapshots.has("three"));
        snapshots.clear();
        assertFalse(snapshots.has("three"));
    }
}
