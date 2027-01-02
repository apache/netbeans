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

import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.HashMap;
import org.netbeans.api.project.Project;
import org.netbeans.api.project.ui.OpenProjects;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;
import org.openide.util.Lookup;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.netbeans.junit.NbTestCase;
import org.netbeans.modules.acp.mcp.spi.McpCallContext;
import org.netbeans.modules.acp.mcp.spi.McpToolProvider;
import org.netbeans.modules.acp.mcp.spi.ProjectPathGuard;

public class GitToolProviderTest extends NbTestCase {

    private GitToolProvider provider;

    public GitToolProviderTest(String name) {
        super(name);
    }

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        provider = new GitToolProvider();
    }

    public void testIsDisabledByDefault() {
        assertFalse(provider.isEnabledByDefault());
    }

    public void testToolCount() {
        List<McpToolProvider.McpToolDefinition> tools = provider.getTools(McpCallContext.OPEN_PROJECTS);
        assertEquals(4, tools.size());
    }

    public void testToolNames() {
        Set<String> names = provider.getTools(McpCallContext.OPEN_PROJECTS).stream()
                .map(McpToolProvider.McpToolDefinition::name)
                .collect(Collectors.toSet());
        assertTrue(names.contains("git_status"));
        assertTrue(names.contains("git_diff"));
        assertTrue(names.contains("git_log"));
        assertTrue(names.contains("file_history"));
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

    public void testFileHistoryRequiresPath() {
        McpToolProvider.McpToolDefinition fileHistory = provider.getTools(McpCallContext.OPEN_PROJECTS).stream()
                .filter(t -> "file_history".equals(t.name()))
                .findFirst()
                .orElseThrow();
        @SuppressWarnings("unchecked")
        List<String> required = (List<String>) fileHistory.inputSchema().get("required");
        assertNotNull(required);
        assertTrue(required.contains("path"));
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

    public void testGitStatusNoRepo() throws Exception {
        Map<String, Object> result = provider.executeTool("git_status",
                Map.of("repoDir", "/nonexistent/repo/path"), McpCallContext.OPEN_PROJECTS);
        assertEquals("error", result.get("status"));
    }

    public void testGitDiffInvalidRevision() throws Exception {
        Map<String, Object> args = new HashMap<>();
        args.put("repoDir", null);
        args.put("target", "HEAD; rm -rf /");
        Map<String, Object> result = provider.executeTool("git_diff", args, McpCallContext.OPEN_PROJECTS);
        assertEquals("error", result.get("status"));
    }

    public void testGitDiffReportsInvalidRevisions() throws Exception {
        clearWorkDir();
        Path repo = getWorkDir().toPath();
        runGit(repo, "init");
        runGit(repo, "-c", "commit.gpgsign=false", "-c", "user.name=Test", "-c", "user.email=test@example.invalid",
                "commit", "--allow-empty", "-m", "Initial commit");
        Project project = new Project() {
            @Override
            public FileObject getProjectDirectory() {
                return FileUtil.toFileObject(repo.toFile());
            }

            @Override
            public Lookup getLookup() {
                return Lookup.EMPTY;
            }
        };
        OpenProjects projects = OpenProjects.getDefault();
        projects.open(new Project[]{project}, false);
        try {
            for (String target : List.of("--ext-diff", "-Ofile")) {
                Map<String, Object> result = provider.executeTool("git_diff",
                        Map.of("repoDir", repo.toString(), "target", target), McpCallContext.OPEN_PROJECTS);
                assertEquals("error", result.get("status"));
                assertEquals("Invalid revision: " + target, result.get("message"));
            }
            Files.writeString(repo.resolve("new-file.txt"), "test");
            Map<String, Object> valid = provider.executeTool("git_diff",
                    Map.of("repoDir", repo.toString(), "target", "HEAD"), McpCallContext.OPEN_PROJECTS);
            assertEquals("ok", valid.get("status"));
            assertEquals(0, ((Number) valid.get("exitCode")).intValue());
            Map<String, Object> unknown = provider.executeTool("git_diff",
                    Map.of("repoDir", repo.toString(), "target", "missing-revision"), McpCallContext.OPEN_PROJECTS);
            assertEquals("error", unknown.get("status"));
            assertTrue(((Number) unknown.get("exitCode")).intValue() != 0);
            assertFalse(((String) unknown.get("output")).isBlank());
        } finally {
            projects.close(new Project[]{project});
        }
    }

    /**
     * A repository above the workspace: the tools show the workspace's folder
     * only, and run nothing the repository configures.
     */
    public void testParentRepositoryShowsOnlyTheWorkspace() throws Exception {
        clearWorkDir();
        Path repo = Files.createDirectory(getWorkDir().toPath().resolve("repo"));
        Path workspace = Files.createDirectories(repo.resolve("sub/project"));
        Path other = Files.createDirectories(repo.resolve("other"));
        runGit(repo, "init");
        Files.writeString(other.resolve("secret.txt"), "secret\n");
        runGit(repo, "add", ".");
        commit(repo, "Secret commit");
        Files.writeString(workspace.resolve("a.txt"), "a\n");
        runGit(repo, "add", ".");
        commit(repo, "Project commit");
        Files.writeString(other.resolve("secret.txt"), "secret changed\n");
        Files.writeString(workspace.resolve("a.txt"), "a changed\n");
        Path externalDiff = getWorkDir().toPath().resolve("external-diff-ran");
        Path fsmonitor = getWorkDir().toPath().resolve("fsmonitor-ran");
        Path filter = getWorkDir().toPath().resolve("filter-ran");
        runGit(repo, "config", "diff.external", "touch '" + externalDiff + "' #");
        runGit(repo, "config", "core.fsmonitor", "touch '" + fsmonitor + "' #");
        // A filter driver, named with characters that -c would not take.
        Files.writeString(repo.resolve(".git/info/attributes"), "*.txt filter=a=b.c\n");
        runGit(repo, "config", "filter.a=b.c.clean", "touch '" + filter + "'; cat");
        runGit(repo, "config", "filter.a=b.c.process", "touch '" + filter + "'");
        runGit(repo, "config", "filter.a=b.c.required", "true");

        Project project = project(workspace);
        OpenProjects.getDefault().open(new Project[]{project}, false);
        try {
            McpCallContext inProject = new McpCallContext(workspace, List.of(), Set.of());

            String status = output(provider.executeTool("git_status", Map.of(), inProject));
            assertTrue(status, status.contains("sub/project/a.txt"));
            assertFalse(status, status.contains("secret"));

            String diff = output(provider.executeTool("git_diff", Map.of(), inProject));
            assertTrue(diff, diff.contains("+a changed"));
            assertFalse(diff, diff.contains("secret"));

            String log = output(provider.executeTool("git_log", Map.of(), inProject));
            assertTrue(log, log.contains("Project commit"));
            assertFalse(log, log.contains("Secret commit"));

            String history = output(provider.executeTool("file_history",
                    Map.of("path", workspace.resolve("a.txt").toString()), inProject));
            assertTrue(history, history.contains("Project commit"));
            assertEquals("Relative to the repository", history, output(provider.executeTool("file_history",
                    Map.of("path", "sub/project/a.txt", "repoDir", workspace.toString()), inProject)));
            for (String outside : List.of(other.resolve("secret.txt").toString(), "other/secret.txt",
                    "sub/project/../../other/secret.txt", ":(top)other/secret.txt")) {
                Map<String, Object> refused = provider.executeTool("file_history",
                        Map.of("path", outside, "repoDir", workspace.toString()), inProject);
                assertEquals(outside + ": " + refused, "error", refused.get("status"));
            }

            assertFalse("The repository's external diff ran", Files.exists(externalDiff));
            assertFalse("The repository's fsmonitor ran", Files.exists(fsmonitor));
            assertFalse("The repository's filter ran", Files.exists(filter));
        } finally {
            OpenProjects.getDefault().close(new Project[]{project});
        }
    }

    /** A repository that asks to verify signatures does not get its gpg program run. */
    public void testLogRunsNoSignatureProgram() throws Exception {
        if (!FileSystems.getDefault().supportedFileAttributeViews().contains("posix")) {
            return; // the fake gpg is a shell script
        }
        clearWorkDir();
        Path repo = Files.createDirectory(getWorkDir().toPath().resolve("repo"));
        Path marker = getWorkDir().toPath().resolve("gpg-ran");
        Path gpg = getWorkDir().toPath().resolve("fake-gpg");
        Files.writeString(gpg, "#!/bin/sh\ntouch '" + marker + "'\n"
                + "echo '-----BEGIN PGP SIGNATURE-----'; echo x; echo '-----END PGP SIGNATURE-----'\n"
                + "echo '[GNUPG:] SIG_CREATED ' >&2\n");
        Files.setPosixFilePermissions(gpg, PosixFilePermissions.fromString("rwx------"));
        runGit(repo, "init");
        Files.writeString(repo.resolve("a.txt"), "a\n");
        runGit(repo, "add", ".");
        runGit(repo, "-c", "gpg.program=" + gpg, "-c", "commit.gpgsign=true", "-c", "user.name=Test",
                "-c", "user.email=test@example.invalid", "commit", "-m", "Signed commit");
        Files.delete(marker);
        runGit(repo, "config", "log.showSignature", "true");
        runGit(repo, "config", "gpg.program", gpg.toString());

        Project project = project(repo);
        OpenProjects.getDefault().open(new Project[]{project}, false);
        try {
            McpCallContext inProject = new McpCallContext(repo, List.of(), Set.of());
            assertTrue(output(provider.executeTool("git_log", Map.of(), inProject)).contains("Signed commit"));
            assertTrue(output(provider.executeTool("file_history", Map.of("path", "a.txt", "repoDir", repo.toString()),
                    inProject)).contains("Signed commit"));
            assertFalse("The repository's gpg program ran", Files.exists(marker));
        } finally {
            OpenProjects.getDefault().close(new Project[]{project});
        }
    }

    /** A file outside the client's folders is reported as such, not as a missing repository. */
    public void testFileHistoryOutsideTheProjects() throws Exception {
        clearWorkDir();
        Path workspace = Files.createDirectory(getWorkDir().toPath().resolve("workspace"));
        Path outside = Files.writeString(getWorkDir().toPath().resolve("outside.txt"), "x");
        McpCallContext context = new McpCallContext(null, List.of(workspace), Set.of());
        Map<String, Object> result = provider.executeTool("file_history", Map.of("path", outside.toString()), context);
        assertEquals(ProjectPathGuard.outsideError(outside.toString(), context), result);
    }

    /** No open project in the repository: it is not the client's. */
    public void testRepositoryOfNoOpenProjectIsRefused() throws Exception {
        clearWorkDir();
        Path repo = Files.createDirectory(getWorkDir().toPath().resolve("repo"));
        runGit(repo, "init");
        Map<String, Object> result = provider.executeTool("git_status", Map.of("repoDir", repo.toString()),
                McpCallContext.OPEN_PROJECTS);
        assertEquals("error", result.get("status"));
    }

    public void testWrongArgumentTypes() throws Exception {
        try {
            provider.executeTool("git_log", Map.of("maxCount", "ten"), McpCallContext.OPEN_PROJECTS);
            fail("maxCount must be an integer");
        } catch (IllegalArgumentException expected) {
            assertEquals("maxCount must be an integer", expected.getMessage());
        }
        try {
            provider.executeTool("git_status", Map.of("repoDir", 1), McpCallContext.OPEN_PROJECTS);
            fail("repoDir must be a string");
        } catch (IllegalArgumentException expected) {
            assertEquals("repoDir must be a string", expected.getMessage());
        }
    }

    /** Only the repository's own filter drivers are turned off: the user's, such as Git LFS, keep working. */
    public void testRepositoryFilterDrivers() throws Exception {
        clearWorkDir();
        Path repo = Files.createDirectory(getWorkDir().toPath().resolve("repo"));
        runGit(repo, "init");
        assertEquals(Set.of(), GitToolProvider.repositoryFilterDrivers(repo.toFile()));
        Path included = getWorkDir().toPath().resolve("included.config");
        Files.writeString(included, "[filter \"included\"]\n\tclean = cat\n");
        runGit(repo, "config", "include.path", included.toString());
        runGit(repo, "config", "filter.local.smudge", "cat\nwith a newline");
        runGit(repo, "config", "filter.dotted.name.process", "x");
        assertEquals(Set.of("included", "local", "dotted.name"), GitToolProvider.repositoryFilterDrivers(repo.toFile()));
        assertEquals(Map.of("filter.local.clean", "", "filter.local.smudge", "", "filter.local.process", "",
                "filter.local.required", "false"), GitToolProvider.filterOverrides(Set.of("local")));
    }

    /** Status does not look into a submodule, where Git would run its configuration. */
    public void testSubmodulesAreNotEntered() throws Exception {
        clearWorkDir();
        Path inner = Files.createDirectory(getWorkDir().toPath().resolve("inner"));
        runGit(inner, "init");
        Files.writeString(inner.resolve("a.txt"), "a\n");
        runGit(inner, "add", ".");
        commit(inner, "Inner commit");
        Path repo = Files.createDirectory(getWorkDir().toPath().resolve("repo"));
        runGit(repo, "init");
        runGit(repo, "-c", "protocol.file.allow=always", "submodule", "add", inner.toString(), "sub");
        commit(repo, "Outer commit");
        Path marker = getWorkDir().toPath().resolve("submodule-fsmonitor-ran");
        runGit(repo.resolve("sub"), "config", "core.fsmonitor", "touch '" + marker + "' #");
        Files.writeString(repo.resolve("sub/a.txt"), "changed\n");

        Project project = project(repo);
        OpenProjects.getDefault().open(new Project[]{project}, false);
        try {
            McpCallContext inProject = new McpCallContext(repo, List.of(), Set.of());
            assertEquals("", output(provider.executeTool("git_status", Map.of(), inProject)));
            assertEquals("", output(provider.executeTool("git_diff", Map.of(), inProject)));
            assertFalse("Git ran in the submodule", Files.exists(marker));
        } finally {
            OpenProjects.getDefault().close(new Project[]{project});
        }
    }

    public void testCommandsRunNothingTheRepositoryConfigures() {
        List<String> command = GitToolProvider.command(List.of("diff"), List.of("sub"));
        assertEquals(List.of("git", "-c", "core.fsmonitor=false", "--literal-pathspecs", "diff", "--", "sub"),
                command);
    }

    private static String output(Map<String, Object> result) {
        assertEquals(result.toString(), "ok", result.get("status"));
        return (String) result.get("output");
    }

    private void commit(Path repo, String message) throws Exception {
        runGit(repo, "-c", "commit.gpgsign=false", "-c", "user.name=Test", "-c", "user.email=test@example.invalid",
                "commit", "-m", message);
    }

    private static Project project(Path directory) {
        return new Project() {
            @Override
            public FileObject getProjectDirectory() {
                return FileUtil.toFileObject(FileUtil.normalizeFile(directory.toFile()));
            }

            @Override
            public Lookup getLookup() {
                return Lookup.EMPTY;
            }
        };
    }

    private void runGit(Path directory, String... arguments) throws Exception {
        List<String> command = new java.util.ArrayList<>();
        command.add("git");
        command.addAll(List.of(arguments));
        Process process = new ProcessBuilder(command).directory(directory.toFile())
                .redirectErrorStream(true).start();
        String output = new String(process.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        assertEquals(output, 0, process.waitFor());
    }

    public void testGitLogInvalidSince() throws Exception {
        Map<String, Object> args = new HashMap<>();
        args.put("repoDir", null);
        args.put("since", "$(evil)");
        Map<String, Object> result = provider.executeTool("git_log", args, McpCallContext.OPEN_PROJECTS);
        assertEquals("error", result.get("status"));
    }

    public void testFileHistoryNullPath() throws Exception {
        Map<String, Object> args = new HashMap<>();
        args.put("repoDir", null);
        args.put("path", null);
        try {
            provider.executeTool("file_history", args, McpCallContext.OPEN_PROJECTS);
            fail("A path is required");
        } catch (IllegalArgumentException expected) {
            assertEquals("path is required", expected.getMessage());
        }
    }

    public void testFileHistoryBlankPath() throws Exception {
        Map<String, Object> args = new HashMap<>();
        args.put("repoDir", null);
        args.put("path", "  ");
        try {
            provider.executeTool("file_history", args, McpCallContext.OPEN_PROJECTS);
            fail("A path is required");
        } catch (IllegalArgumentException expected) {
            assertEquals("path is required", expected.getMessage());
        }
    }
}
