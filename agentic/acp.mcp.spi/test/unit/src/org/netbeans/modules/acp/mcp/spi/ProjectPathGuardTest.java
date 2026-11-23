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
package org.netbeans.modules.acp.mcp.spi;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.netbeans.api.project.Project;
import org.netbeans.api.project.ui.OpenProjects;
import org.netbeans.junit.NbTestCase;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;
import org.openide.util.Lookup;

public class ProjectPathGuardTest extends NbTestCase {

    private static final McpCallContext ALL = McpCallContext.OPEN_PROJECTS;

    public ProjectPathGuardTest(String name) {
        super(name);
    }

    public void testNullPathReturnsFalse() {
        assertFalse(ProjectPathGuard.isAllowed(null, ALL));
    }

    public void testBlankPathReturnsFalse() {
        assertFalse(ProjectPathGuard.isAllowed("  ", ALL));
    }

    public void testEmptyPathReturnsFalse() {
        assertFalse(ProjectPathGuard.isAllowed("", ALL));
    }

    public void testNonexistentPathReturnsFalse() {
        assertFalse(ProjectPathGuard.isAllowed("/surely/nonexistent/path/12345", ALL));
    }

    public void testOutsideProjectError() {
        Map<String, Object> result = ProjectPathGuard.outsideError("/some/path", ALL);
        assertEquals("error", result.get("status"));
        String message = (String) result.get("message");
        assertNotNull(message);
        assertTrue(message.contains("/some/path"));
    }

    public void testOutsideWorkspaceErrorNamesTheWorkspace() {
        McpCallContext context = new McpCallContext(Path.of("/work"), List.of(), Set.of(), false);
        String message = (String) ProjectPathGuard.outsideError("/some/path", context).get("message");
        assertTrue(message, message.contains("/some/path"));
        assertTrue(message, message.contains(File.separator + "work"));
    }

    public void testWorkspaceNarrowsTheOpenProjects() throws Exception {
        Path root = getWorkDir().toPath().toRealPath();
        Path a = Files.createDirectories(root.resolve("a"));
        Path aModule = Files.createDirectories(a.resolve("module"));
        Path b = Files.createDirectories(root.resolve("b"));
        Path extra = Files.createDirectories(root.resolve("extra"));
        Path outside = Files.createDirectories(root.resolve("outside"));
        Project projectA = project(a);
        Project projectB = project(b);
        OpenProjects.getDefault().open(new Project[]{projectA, projectB}, false);
        try {
            String inA = Files.writeString(aModule.resolve("A.java"), "").toString();
            String inB = Files.writeString(b.resolve("B.java"), "").toString();
            String inExtra = Files.writeString(extra.resolve("E.txt"), "").toString();
            String elsewhere = Files.writeString(outside.resolve("O.txt"), "").toString();

            assertTrue(ProjectPathGuard.isAllowed(inA, ALL));
            assertTrue(ProjectPathGuard.isAllowed(inB, ALL));
            assertFalse(ProjectPathGuard.isAllowed(inExtra, ALL));
            assertEquals(List.of(projectA, projectB), ProjectPathGuard.openProjects(ALL));

            McpCallContext inProjectA = new McpCallContext(a, List.of(extra), Set.of(), false);
            assertTrue(ProjectPathGuard.isAllowed(inA, inProjectA));
            assertFalse("another open project is outside the workspace",
                    ProjectPathGuard.isAllowed(inB, inProjectA));
            assertTrue("an allowed folder needs no project", ProjectPathGuard.isAllowed(inExtra, inProjectA));
            assertFalse(ProjectPathGuard.isAllowed(elsewhere, inProjectA));
            assertFalse("no way out with ..",
                    ProjectPathGuard.isAllowed(a.resolve("../b/B.java").toString(), inProjectA));
            assertEquals(List.of(projectA), ProjectPathGuard.openProjects(inProjectA));
            assertNotNull(ProjectPathGuard.requireAllowed(inProjectA, inA, inB));
            assertNull(ProjectPathGuard.requireAllowed(inProjectA, inA, inExtra, null, " "));

            McpCallContext inModule = new McpCallContext(aModule, List.of(), Set.of(), false);
            assertEquals("a project containing the workspace is the workspace's",
                    List.of(projectA), ProjectPathGuard.openProjects(inModule));
            assertTrue(ProjectPathGuard.isAllowed(inA, inModule));
            assertFalse("the rest of the project is outside the workspace",
                    ProjectPathGuard.isAllowed(a.toString(), inModule));

            McpCallContext withB = new McpCallContext(a, List.of(b), Set.of(), false);
            assertEquals("a project in an allowed folder is the client's too",
                    List.of(projectA, projectB), ProjectPathGuard.openProjects(withB));
            assertTrue(ProjectPathGuard.isAllowed(inB, withB));

            McpCallContext aroundBoth = new McpCallContext(root, List.of(), Set.of(), false);
            assertEquals(List.of(projectA, projectB), ProjectPathGuard.openProjects(aroundBoth));
            assertTrue(ProjectPathGuard.isAllowed(inB, aroundBoth));
            assertFalse("a folder of the workspace that is in no open project",
                    ProjectPathGuard.isAllowed(elsewhere, aroundBoth));
        } finally {
            OpenProjects.getDefault().close(new Project[]{projectA, projectB});
        }
    }

    public void testLinkOutOfTheWorkspaceIsRefused() throws Exception {
        Path root = getWorkDir().toPath().toRealPath();
        Path a = Files.createDirectories(root.resolve("a"));
        Path b = Files.createDirectories(root.resolve("b"));
        Path link;
        try {
            link = Files.createSymbolicLink(a.resolve("link"), b);
        } catch (UnsupportedOperationException | java.io.IOException ex) {
            return; // no symbolic links on this file system
        }
        Project projectA = project(a);
        Project projectB = project(b);
        OpenProjects.getDefault().open(new Project[]{projectA, projectB}, false);
        try {
            Files.writeString(b.resolve("B.java"), "");
            McpCallContext inProjectA = new McpCallContext(a, List.of(), Set.of(), false);
            assertFalse(ProjectPathGuard.isAllowed(link.resolve("B.java").toString(), inProjectA));
        } finally {
            OpenProjects.getDefault().close(new Project[]{projectA, projectB});
        }
    }

    private static Project project(Path dir) {
        FileObject fo = FileUtil.toFileObject(dir.toFile());
        return new Project() {
            @Override
            public FileObject getProjectDirectory() {
                return fo;
            }

            @Override
            public Lookup getLookup() {
                return Lookup.EMPTY;
            }
        };
    }
}
