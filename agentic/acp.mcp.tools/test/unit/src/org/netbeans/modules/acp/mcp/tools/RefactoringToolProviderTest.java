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
package org.netbeans.modules.acp.mcp.tools;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;
import org.netbeans.api.project.Project;
import org.netbeans.api.project.ui.OpenProjects;
import org.netbeans.junit.NbTestCase;
import org.netbeans.modules.acp.mcp.spi.McpCallContext;
import org.netbeans.modules.acp.mcp.spi.McpToolProvider;
import org.netbeans.modules.refactoring.api.Problem;
import org.netbeans.modules.refactoring.api.RenameRefactoring;
import org.netbeans.modules.refactoring.api.SafeDeleteRefactoring;
import org.netbeans.modules.refactoring.spi.RefactoringElementsBag;
import org.netbeans.modules.refactoring.spi.RefactoringPlugin;
import org.netbeans.modules.refactoring.spi.RefactoringPluginFactory;
import org.netbeans.modules.refactoring.spi.SimpleRefactoringElementImplementation;
import org.netbeans.modules.refactoring.spi.Transaction;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;
import org.openide.text.PositionBounds;
import org.openide.util.Lookup;
import org.openide.util.test.MockLookup;

public class RefactoringToolProviderTest extends NbTestCase {

    private RefactoringToolProvider provider;

    public RefactoringToolProviderTest(String name) {
        super(name);
    }

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        provider = new RefactoringToolProvider();
    }

    public void testIsDisabledByDefault() {
        assertFalse(provider.isEnabledByDefault());
    }

    public void testToolCount() {
        List<McpToolProvider.McpToolDefinition> tools = provider.getTools(McpCallContext.OPEN_PROJECTS);
        assertEquals(5, tools.size());
    }

    public void testToolNames() {
        Set<String> names = provider.getTools(McpCallContext.OPEN_PROJECTS).stream()
                .map(McpToolProvider.McpToolDefinition::name)
                .collect(Collectors.toSet());
        assertTrue(names.contains("rename_file"));
        assertTrue(names.contains("move_refactor"));
        assertTrue(names.contains("safe_delete_file"));
        assertTrue(names.contains("find_file_usages"));
        assertTrue(names.contains("copy_class"));
    }

    public void testToolDefinitionsHaveDescriptions() {
        for (McpToolProvider.McpToolDefinition tool : provider.getTools(McpCallContext.OPEN_PROJECTS)) {
            assertNotNull("Tool " + tool.name() + " should have a description", tool.description());
            assertFalse("Tool " + tool.name() + " description should not be empty",
                    tool.description().isEmpty());
        }
    }

    public void testToolDefinitionsHaveSchemas() {
        for (McpToolProvider.McpToolDefinition tool : provider.getTools(McpCallContext.OPEN_PROJECTS)) {
            Map<String, Object> schema = tool.inputSchema();
            assertNotNull("Tool " + tool.name() + " should have a schema", schema);
            assertEquals("object", schema.get("type"));
            assertNotNull("Tool " + tool.name() + " should have properties", schema.get("properties"));
        }
    }

    public void testRenameRequiredParams() {
        McpToolProvider.McpToolDefinition rename = findTool("rename_file");
        @SuppressWarnings("unchecked")
        List<String> required = (List<String>) rename.inputSchema().get("required");
        assertTrue(required.contains("filePath"));
        assertTrue(required.contains("newName"));
    }

    public void testMoveRefactorRequiredParams() {
        McpToolProvider.McpToolDefinition move = findTool("move_refactor");
        @SuppressWarnings("unchecked")
        List<String> required = (List<String>) move.inputSchema().get("required");
        assertTrue(required.contains("filePath"));
        assertTrue(required.contains("targetDirectory"));
    }

    public void testSafeDeleteRequiredParams() {
        McpToolProvider.McpToolDefinition safeDelete = findTool("safe_delete_file");
        @SuppressWarnings("unchecked")
        List<String> required = (List<String>) safeDelete.inputSchema().get("required");
        assertTrue(required.contains("filePath"));
    }

    public void testFindUsagesRequiredParams() {
        McpToolProvider.McpToolDefinition findUsages = findTool("find_file_usages");
        @SuppressWarnings("unchecked")
        List<String> required = (List<String>) findUsages.inputSchema().get("required");
        assertTrue(required.contains("filePath"));
    }

    public void testCopyClassRequiredParams() {
        McpToolProvider.McpToolDefinition copyClass = findTool("copy_class");
        @SuppressWarnings("unchecked")
        List<String> required = (List<String>) copyClass.inputSchema().get("required");
        assertTrue(required.contains("filePath"));
        assertTrue(required.contains("newName"));
    }

    public void testUnknownToolThrows() {
        try {
            provider.executeTool("nonexistent", Map.of(), McpCallContext.OPEN_PROJECTS);
            fail("Expected IllegalArgumentException");
        } catch (IllegalArgumentException ex) {
            assertTrue(ex.getMessage().contains("nonexistent"));
        } catch (Exception ex) {
            fail("Expected IllegalArgumentException, got " + ex.getClass().getSimpleName());
        }
    }

    public void testRenameNullFilePath() throws Exception {
        Map<String, Object> args = new HashMap<>();
        args.put("filePath", null);
        args.put("newName", "NewName");
        assertInvalid(() -> provider.executeTool("rename_file", args, McpCallContext.OPEN_PROJECTS));
    }

    public void testRenameBlankFilePath() throws Exception {
        assertInvalid(() -> provider.executeTool("rename_file",
                Map.of("filePath", "  ", "newName", "NewName"), McpCallContext.OPEN_PROJECTS));
    }

    public void testRenameNullNewName() throws Exception {
        Map<String, Object> args = new HashMap<>();
        args.put("filePath", "/some/File.java");
        args.put("newName", null);
        assertInvalid(() -> provider.executeTool("rename_file", args, McpCallContext.OPEN_PROJECTS));
    }

    public void testRenameBlankNewName() throws Exception {
        assertInvalid(() -> provider.executeTool("rename_file",
                Map.of("filePath", "/some/File.java", "newName", ""), McpCallContext.OPEN_PROJECTS));
    }

    public void testMoveNullFilePath() throws Exception {
        Map<String, Object> args = new HashMap<>();
        args.put("filePath", null);
        args.put("targetDirectory", "/some/dir");
        assertInvalid(() -> provider.executeTool("move_refactor", args, McpCallContext.OPEN_PROJECTS));
    }

    public void testMoveNullTargetDir() throws Exception {
        Map<String, Object> args = new HashMap<>();
        args.put("filePath", "/some/File.java");
        args.put("targetDirectory", null);
        assertInvalid(() -> provider.executeTool("move_refactor", args, McpCallContext.OPEN_PROJECTS));
    }

    public void testSafeDeleteDoesNotCommitWhenPluginReportsReferences() throws Exception {
        clearWorkDir();
        Path folder = getWorkDir().toPath();
        Path target = Files.writeString(folder.resolve("Target.java"), "class Target {}");
        Files.writeString(folder.resolve("Caller.java"), "class Caller { Target target; }");
        AtomicBoolean committed = new AtomicBoolean();
        RefactoringPluginFactory pluginFactory = refactoring -> {
            if (!(refactoring instanceof SafeDeleteRefactoring)) {
                return null;
            }
            return new RefactoringPlugin() {
                @Override
                public Problem preCheck() {
                    return null;
                }

                @Override
                public Problem checkParameters() {
                    return null;
                }

                @Override
                public Problem fastCheckParameters() {
                    return null;
                }

                @Override
                public void cancelRequest() {
                }

                @Override
                public Problem prepare(RefactoringElementsBag elements) {
                    elements.registerTransaction(new Transaction() {
                        @Override
                        public void commit() {
                            committed.set(true);
                        }

                        @Override
                        public void rollback() {
                        }
                    });
                    return new Problem(false, "Caller.java references Target");
                }
            };
        };
        MockLookup.setInstances(pluginFactory);
        Project project = new Project() {
            @Override
            public FileObject getProjectDirectory() {
                return FileUtil.toFileObject(folder.toFile());
            }

            @Override
            public Lookup getLookup() {
                return Lookup.EMPTY;
            }
        };
        Project[] projects = {project};
        OpenProjects openProjects = OpenProjects.getDefault();
        try {
            openProjects.open(projects, false);
            var result = provider.executeTool("safe_delete_file", Map.of("filePath", target.toString()), McpCallContext.OPEN_PROJECTS);
            assertEquals(Boolean.FALSE, result.get("deleted"));
            assertEquals(List.of("Caller.java references Target"), result.get("warnings"));
            assertFalse(committed.get());
            assertTrue(Files.exists(target));
        } finally {
            openProjects.close(projects);
            MockLookup.setInstances();
        }
    }

    public void testRefactoringOutsideTheWorkspaceChangesNothing() throws Exception {
        clearWorkDir();
        Path root = getWorkDir().toPath().toRealPath();
        Path a = Files.createDirectories(root.resolve("a"));
        Path b = Files.createDirectories(root.resolve("b"));
        Path renamed = Files.writeString(a.resolve("notes.txt"), "notes");
        Path user = Files.writeString(b.resolve("uses-notes.txt"), "see notes.txt");
        AtomicBoolean committed = new AtomicBoolean();
        RefactoringPluginFactory pluginFactory = refactoring -> {
            if (!(refactoring instanceof RenameRefactoring)) {
                return null;
            }
            return new RefactoringPlugin() {
                @Override
                public Problem preCheck() {
                    return null;
                }

                @Override
                public Problem checkParameters() {
                    return null;
                }

                @Override
                public Problem fastCheckParameters() {
                    return null;
                }

                @Override
                public void cancelRequest() {
                }

                @Override
                public Problem prepare(RefactoringElementsBag elements) {
                    elements.add(refactoring, new SimpleRefactoringElementImplementation() {
                        @Override
                        public String getText() {
                            return "notes.txt";
                        }

                        @Override
                        public String getDisplayText() {
                            return "notes.txt";
                        }

                        @Override
                        public void performChange() {
                            committed.set(true);
                        }

                        @Override
                        public Lookup getLookup() {
                            return Lookup.EMPTY;
                        }

                        @Override
                        public FileObject getParentFile() {
                            return FileUtil.toFileObject(user.toFile());
                        }

                        @Override
                        public PositionBounds getPosition() {
                            return null;
                        }
                    });
                    return null;
                }
            };
        };
        MockLookup.setInstances(pluginFactory);
        Project[] projects = {project(a), project(b)};
        OpenProjects openProjects = OpenProjects.getDefault();
        try {
            openProjects.open(projects, false);
            McpCallContext inA = new McpCallContext(a, List.of(), Set.of());
            Map<String, Object> result = provider.executeTool("rename_file",
                    Map.of("filePath", renamed.toString(), "newName", "renamed"), inA);
            assertEquals("error", result.get("status"));
            assertEquals(List.of(user.toString()), result.get("outsideFiles"));
            assertTrue((String) result.get("message"), ((String) result.get("message")).contains(a.toString()));
            assertFalse(committed.get());
            assertTrue(Files.exists(renamed));

            McpCallContext withB = new McpCallContext(a, List.of(b), Set.of());
            result = provider.executeTool("rename_file",
                    Map.of("filePath", renamed.toString(), "newName", "renamed"), withB);
            assertEquals(result.toString(), "ok", result.get("status"));
            assertTrue("an allowed folder may be changed", committed.get());
        } finally {
            openProjects.close(projects);
            MockLookup.setInstances();
        }
    }

    public void testArgumentsOutsideTheWorkspaceAreRefused() throws Exception {
        clearWorkDir();
        Path root = getWorkDir().toPath().toRealPath();
        Path a = Files.createDirectories(root.resolve("a"));
        Path b = Files.createDirectories(root.resolve("b"));
        Path inA = Files.writeString(a.resolve("A.txt"), "a");
        Path inB = Files.writeString(b.resolve("B.txt"), "b");
        Project[] projects = {project(a), project(b)};
        OpenProjects.getDefault().open(projects, false);
        try {
            McpCallContext context = new McpCallContext(a, List.of(), Set.of());
            for (Map<String, Object> call : List.of(
                    Map.<String, Object>of("tool", "rename_file", "filePath", inB.toString(), "newName", "x"),
                    Map.<String, Object>of("tool", "move_refactor", "filePath", inA.toString(),
                            "targetDirectory", b.toString()),
                    Map.<String, Object>of("tool", "copy_class", "filePath", inA.toString(), "newName", "x",
                            "targetDirectory", b.toString()),
                    Map.<String, Object>of("tool", "safe_delete_file", "filePath", inB.toString()),
                    Map.<String, Object>of("tool", "find_file_usages", "filePath", inB.toString()))) {
                Map<String, Object> args = new HashMap<>(call);
                String tool = (String) args.remove("tool");
                Map<String, Object> result = provider.executeTool(tool, args, context);
                assertEquals(tool, "error", result.get("status"));
                assertTrue(tool + ": " + result.get("message"),
                        ((String) result.get("message")).startsWith("Path is outside the open projects in " + a));
            }
            assertTrue(Files.exists(inA));
            assertTrue(Files.exists(inB));
        } finally {
            OpenProjects.getDefault().close(projects);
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

    public void testSafeDeleteNullFilePath() throws Exception {
        Map<String, Object> args = new HashMap<>();
        args.put("filePath", null);
        assertInvalid(() -> provider.executeTool("safe_delete_file", args, McpCallContext.OPEN_PROJECTS));
    }

    public void testFindUsagesNullFilePath() throws Exception {
        Map<String, Object> args = new HashMap<>();
        args.put("filePath", null);
        assertInvalid(() -> provider.executeTool("find_file_usages", args, McpCallContext.OPEN_PROJECTS));
    }

    public void testCopyNullFilePath() throws Exception {
        Map<String, Object> args = new HashMap<>();
        args.put("filePath", null);
        args.put("newName", "Copy");
        assertInvalid(() -> provider.executeTool("copy_class", args, McpCallContext.OPEN_PROJECTS));
    }

    public void testCopyNullNewName() throws Exception {
        Map<String, Object> args = new HashMap<>();
        args.put("filePath", "/some/File.java");
        args.put("newName", null);
        assertInvalid(() -> provider.executeTool("copy_class", args, McpCallContext.OPEN_PROJECTS));
    }

    private McpToolProvider.McpToolDefinition findTool(String name) {
        return provider.getTools(McpCallContext.OPEN_PROJECTS).stream()
                .filter(t -> name.equals(t.name()))
                .findFirst()
                .orElseThrow(() -> new RuntimeException("Tool not found: " + name));
    }

    /** A new name stays in the file's folder. */
    public void testNewNameIsAName() throws Exception {
        for (String newName : List.of("../Escaped", "sub/Name", "sub\\Name", "..", "-x")) {
            for (String tool : List.of("rename_file", "copy_class")) {
                try {
                    provider.executeTool(tool, Map.of("filePath", "/some/File.java", "newName", newName),
                            McpCallContext.OPEN_PROJECTS);
                    fail(tool + " accepted " + newName);
                } catch (IllegalArgumentException expected) {
                    assertTrue(expected.getMessage(), expected.getMessage().startsWith("newName must be a name"));
                }
            }
        }
    }

    /** A missing or wrong argument is invalid parameters, not an error result. */
    private static void assertInvalid(java.util.concurrent.Callable<?> call) throws Exception {
        try {
            call.call();
            fail("Expected invalid arguments");
        } catch (IllegalArgumentException expected) {
            // The server answers it as invalid parameters.
        }
    }

    /** No file tool changes a Git directory: hooks and configuration stay as they are. */
    public void testFileToolsLeaveGitDirectoriesAlone() throws Exception {
        clearWorkDir();
        Path root = getWorkDir().toPath().toRealPath();
        Path hooks = java.nio.file.Files.createDirectories(root.resolve(".git/hooks"));
        Path sample = java.nio.file.Files.writeString(hooks.resolve("pre-commit.sample"), "#!/bin/sh\n");
        Path source = java.nio.file.Files.writeString(
                java.nio.file.Files.createDirectories(root.resolve("src")).resolve("hook.sh"), "#!/bin/sh\n");
        McpCallContext context = new McpCallContext(null, List.of(root), Set.of());
        List<Map<String, Object>> calls = List.of(
                Map.of("tool", "rename_file", "filePath", sample.toString(), "newName", "pre-commit"),
                Map.of("tool", "safe_delete_file", "filePath", sample.toString()),
                Map.of("tool", "move_refactor", "filePath", source.toString(), "targetDirectory", hooks.toString()),
                Map.of("tool", "copy_class", "filePath", source.toString(), "newName", "pre-commit",
                        "targetDirectory", hooks.toString()));
        for (Map<String, Object> call : calls) {
            Map<String, Object> arguments = new java.util.HashMap<>(call);
            String tool = (String) arguments.remove("tool");
            Map<String, Object> result = provider.executeTool(tool, arguments, context);
            assertEquals(call + ": " + result, "error", result.get("status"));
            assertTrue(call + ": " + result, ((String) result.get("message")).startsWith("Changing files in a Git directory"));
        }
        try {
            provider.executeTool("rename_file", Map.of("filePath", source.toString(), "newName", ".GIT"), context);
            fail("A file named .git would point Git at another directory");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().startsWith("newName must be a name"));
        }
        assertTrue(java.nio.file.Files.exists(sample));
        assertFalse(java.nio.file.Files.exists(hooks.resolve("pre-commit")));
        assertFalse(java.nio.file.Files.exists(hooks.resolve("hook.sh")));
    }
}
