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

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.regex.Pattern;
import org.netbeans.api.project.Project;
import org.netbeans.modules.acp.mcp.spi.McpCallContext;
import org.netbeans.modules.acp.mcp.spi.McpToolProvider;
import org.netbeans.modules.acp.mcp.spi.ProjectPathGuard;
import org.netbeans.modules.acp.mcp.spi.ToolArguments;
import org.netbeans.modules.acp.mcp.spi.ToolResult;
import org.openide.filesystems.FileUtil;
import org.openide.util.lookup.ServiceProvider;

@ServiceProvider(service = McpToolProvider.class)
public final class GitToolProvider implements McpToolProvider {

    private static final Logger LOG = Logger.getLogger(GitToolProvider.class.getName());
    private static final Pattern SAFE_REV = Pattern.compile("^[A-Za-z0-9._/~^:-]+$");

    @Override
    public boolean isEnabledByDefault() {
        return false;
    }

    private static final Map<String, Object> REPO_DIR = Map.of("type", "string", // NOI18N
            "description", "Absolute path to the repository, or a folder in it. " // NOI18N
            + "If not provided, uses the first Git repository of the open projects."); // NOI18N

    @Override
    public List<McpToolDefinition> getTools(McpCallContext context) {
        List<McpToolDefinition> tools = new ArrayList<>();

        tools.add(new McpToolDefinition(
                "git_status",
                "Show git status of the repository.",
                Map.of(
                        "type", "object",
                        "properties", Map.of(
                                "repoDir", REPO_DIR
                        )
                )
        ));

        tools.add(new McpToolDefinition(
                "git_diff",
                "Show git diff (staged, unstaged, or of a specific commit).",
                Map.of(
                        "type", "object",
                        "properties", Map.of(
                                "repoDir", REPO_DIR,
                                "target", Map.of("type", "string",
                                        "description", "e.g. 'HEAD', a commit hash, or 'staged'")
                        )
                )
        ));

        tools.add(new McpToolDefinition(
                "git_log",
                "Show the commit history of the repository (hash, date, author, subject per line).",
                Map.of(
                        "type", "object",
                        "properties", Map.of(
                                "repoDir", REPO_DIR,
                                "maxCount", Map.of("type", "integer",
                                        "description", "Maximum number of commits to return (default 20, max 1000)"),
                                "since", Map.of("type", "string",
                                        "description", "Only commits after this date, e.g. '2026-09-01' or '2 weeks ago'")
                        )
                )
        ));

        tools.add(new McpToolDefinition(
                "file_history",
                "Show the commit history of a single file, including each version's patch.",
                Map.of(
                        "type", "object",
                        "properties", Map.of(
                                "repoDir", REPO_DIR,
                                "path", Map.of("type", "string",
                                        "description", "Path to the file (absolute or relative to repo root)"),
                                "maxCount", Map.of("type", "integer",
                                        "description", "Maximum number of commits to return (default 10)")
                        ),
                        "required", List.of("path")
                )
        ));

        return tools;
    }

    @Override
    public Map<String, Object> executeTool(String name, Map<String, Object> arguments, McpCallContext context)
            throws Exception {
        return switch (name) {
            case "git_status" -> gitStatus(arguments, context);
            case "git_diff" -> gitDiff(arguments, context);
            case "git_log" -> gitLog(arguments, context);
            case "file_history" -> fileHistory(arguments, context);
            default -> throw new IllegalArgumentException("Unknown tool: " + name);
        };
    }

    private Map<String, Object> gitStatus(Map<String, Object> args, McpCallContext context) throws Exception {
        Repository repo = resolveRepository(ToolArguments.string(args, "repoDir"), context);
        if (repo == null) {
            return noRepository();
        }
        return runGit(repo.root(), command(List.of("status", "--short", NO_SUBMODULE_STATUS), repo.pathspecs()));
    }

    private Map<String, Object> gitDiff(Map<String, Object> args, McpCallContext context) throws Exception {
        String target = ToolArguments.string(args, "target");
        Repository repo = resolveRepository(ToolArguments.string(args, "repoDir"), context);
        if (repo == null) {
            return noRepository();
        }
        List<String> diff = new ArrayList<>(DIFF);
        if ("staged".equalsIgnoreCase(target)) {
            diff.add("--cached");
        } else if (target != null) {
            if (target.startsWith("-") || !SAFE_REV.matcher(target).matches()) {
                return ToolResult.error("Invalid revision: " + target);
            }
            diff.add(target);
        }
        return runGit(repo.root(), command(diff, repo.pathspecs()));
    }

    private Map<String, Object> gitLog(Map<String, Object> args, McpCallContext context) throws Exception {
        int maxCount = ToolArguments.integer(args, "maxCount", 20, 1, 1000);
        String since = ToolArguments.string(args, "since");
        Repository repo = resolveRepository(ToolArguments.string(args, "repoDir"), context);
        if (repo == null) {
            return noRepository();
        }

        List<String> log = new ArrayList<>(List.of("log", NO_SIGNATURES,
                "--no-color", "--date=iso-strict",
                "--pretty=format:%h%x09%ad%x09%an%x09%s",
                "--max-count=" + maxCount));
        if (since != null) {
            if (!Pattern.matches("^[A-Za-z0-9 .:/_+~-]+$", since)) {
                return ToolResult.error("Invalid since value: " + since);
            }
            log.add("--since=" + since);
        }
        return runGit(repo.root(), command(log, repo.pathspecs()));
    }

    private Map<String, Object> fileHistory(Map<String, Object> args, McpCallContext context) throws Exception {
        String filePath = ToolArguments.requireString(args, "path");
        String repoDir = ToolArguments.string(args, "repoDir");
        int maxCount = ToolArguments.integer(args, "maxCount", 10, 1, 100);
        File file = new File(filePath);
        if (file.isAbsolute() && !ProjectPathGuard.isAllowed(filePath, context)) {
            return ProjectPathGuard.outsideError(filePath, context);
        }
        if (repoDir == null && file.isAbsolute()) {
            // The repository of the file, not the first one of the open projects.
            repoDir = file.getParent();
        }
        Repository repo = resolveRepository(repoDir, context);
        if (repo == null) {
            return noRepository();
        }
        if (!file.isAbsolute()) {
            file = new File(repo.root(), filePath);
        }
        if (!ProjectPathGuard.isAllowed(file.getPath(), context)) {
            return ProjectPathGuard.outsideError(filePath, context);
        }
        Path root = ProjectPathGuard.canonical(repo.root().toPath());
        Path canonicalFile = ProjectPathGuard.canonical(FileUtil.normalizeFile(file).toPath());
        if (!canonicalFile.startsWith(root) || canonicalFile.equals(root)) {
            return ToolResult.error("File path is outside the repository");
        }
        List<String> log = new ArrayList<>(List.of("log", NO_SIGNATURES, "--follow", "-p", "--no-ext-diff",
                "--no-textconv", NO_SUBMODULE_STATUS, "--no-color", "--date=iso-strict", "--pretty=format:%h|%ad|%an|%s",
                "--max-count=" + maxCount));
        return runGit(repo.root(), command(log, List.of(pathspec(root, canonicalFile))));
    }

    private static Map<String, Object> noRepository() {
        return ToolResult.error("No git repository found in the open projects");
    }

    /**
     * A repository the client may look at, and the folders of it it may see,
     * as pathspecs: when the repository holds more than the client's folders,
     * for instance a repository above the workspace, the commands show only
     * those folders.
     */
    record Repository(File root, List<String> pathspecs) {
    }

    private static Repository resolveRepository(String repoDir, McpCallContext context) {
        if (repoDir != null) {
            File dir = ProjectPathGuard.resolve(repoDir, context);
            if (dir == null || !ProjectPathGuard.isAllowed(dir.getPath(), context)) {
                return null;
            }
            return repository(findGitRoot(dir), context);
        }
        for (Project p : ProjectPathGuard.openProjects(context)) {
            File projectDir = FileUtil.toFile(p.getProjectDirectory());
            Repository repo = projectDir == null ? null : repository(findGitRoot(projectDir), context);
            if (repo != null) {
                return repo;
            }
        }
        return null;
    }

    private static Repository repository(File gitRoot, McpCallContext context) {
        if (gitRoot == null) {
            return null;
        }
        List<String> pathspecs = pathspecs(ProjectPathGuard.canonical(gitRoot.toPath()), context);
        return pathspecs.isEmpty() ? null : new Repository(gitRoot, pathspecs);
    }

    /**
     * The client's folders in the repository, relative to its root: {@code "."}
     * when one of them holds the whole repository; none if the repository is
     * not the client's.
     */
    static List<String> pathspecs(Path root, McpCallContext context) {
        Set<String> pathspecs = new LinkedHashSet<>();
        for (Path folder : ProjectPathGuard.allowedFolders(context)) {
            if (root.startsWith(folder)) {
                return List.of(".");
            }
            if (folder.startsWith(root)) {
                pathspecs.add(pathspec(root, folder));
            }
        }
        return List.copyOf(pathspecs);
    }

    private static String pathspec(Path root, Path path) {
        String relative = root.relativize(path).toString().replace(File.separatorChar, '/');
        return relative.isEmpty() ? "." : relative;
    }

    /**
     * A Git command that runs nothing the repository configures: no fsmonitor
     * hook, no external diff or text conversion, and pathspecs taken literally,
     * so that {@code :(top)} does not leave the client's folders. The filter
     * drivers of the repository are turned off when it runs: see
     * {@link #repositoryFilterDrivers}.
     */
    static List<String> command(List<String> arguments, List<String> pathspecs) {
        List<String> command = new ArrayList<>(List.of("git", "-c", "core.fsmonitor=false", "--literal-pathspecs"));
        command.addAll(arguments);
        command.add("--");
        command.addAll(pathspecs);
        return command;
    }

    /**
     * Status and diff look at the commits of submodules, not into them: Git
     * would run status in each one, with its own configuration.
     */
    private static final String NO_SUBMODULE_STATUS = "--ignore-submodules=dirty"; // NOI18N
    /**
     * Log shows no signatures: a repository can set {@code log.showSignature}
     * and {@code gpg.program}, which Git would run to verify them.
     */
    private static final String NO_SIGNATURES = "--no-show-signature"; // NOI18N
    private static final List<String> DIFF = List.of("diff", "--no-ext-diff", "--no-textconv", "--no-color",
            NO_SUBMODULE_STATUS);
    /** The settings of a filter driver: emptied, a driver runs nothing. */
    private static final Map<String, String> NO_FILTER = Map.of("clean", "", "smudge", "", "process", "", // NOI18N
            "required", "false"); // NOI18N
    private static final int MAX_PARENT_DEPTH = 10;
    private static final int MAX_OUTPUT_CHARS = 500_000;

    private static File findGitRoot(File dir) {
        File current = dir;
        for (int depth = 0; current != null && depth < MAX_PARENT_DEPTH; depth++) {
            if (new File(current, ".git").exists()) {
                return current;
            }
            current = current.getParentFile();
        }
        return null;
    }

    /** Kills Git and what it started, such as a filter or a hook still running. */
    private static void destroyWithDescendants(Process process) {
        List<ProcessHandle> descendants = process.descendants().toList();
        process.destroyForcibly();
        descendants.forEach(ProcessHandle::destroyForcibly);
    }

    /**
     * The filter drivers that the repository's own configuration defines,
     * in {@code .git/config}, a worktree's configuration or a file they
     * include. Git runs their commands on the files that status and diff
     * read. Those of the user's global and system configuration, such as
     * Git LFS, are the user's own and keep working.
     *
     * @throws IOException if the configuration cannot be read
     */
    static Set<String> repositoryFilterDrivers(File root) throws IOException, InterruptedException {
        Map<String, Object> result = run(root, List.of("git", "config", "--show-scope", "--includes", // NOI18N
                "-z", "--get-regexp", "^filter\\."), Map.of()); // NOI18N
        Object exitCode = result.get("exitCode");
        if (Integer.valueOf(1).equals(exitCode)) {
            return Set.of(); // none
        }
        if (!Integer.valueOf(0).equals(exitCode)) {
            throw new IOException("Cannot read the Git configuration of " + root + ": " // NOI18N
                    + result.get("output")); // NOI18N
        }
        // Pairs of a scope and a key with its value after a newline, each ended by a NUL.
        String[] fields = ((String) result.get("output")).split("\0"); // NOI18N
        Set<String> drivers = new TreeSet<>();
        for (int i = 0; i + 1 < fields.length; i += 2) {
            String scope = fields[i];
            int newline = fields[i + 1].indexOf('\n');
            String key = newline < 0 ? fields[i + 1] : fields[i + 1].substring(0, newline);
            int last = key.lastIndexOf('.');
            if (("local".equals(scope) || "worktree".equals(scope)) // NOI18N
                    && key.startsWith("filter.") && last > "filter.".length()) { // NOI18N
                drivers.add(key.substring("filter.".length(), last)); // NOI18N
            }
        }
        return drivers;
    }

    /**
     * Runs Git with the repository's filter drivers turned off. They are set
     * through the environment, which, unlike {@code -c}, takes any driver name.
     */
    static Map<String, String> filterOverrides(Set<String> drivers) {
        Map<String, String> config = new LinkedHashMap<>();
        for (String driver : drivers) {
            NO_FILTER.forEach((name, value) -> config.put("filter." + driver + "." + name, value)); // NOI18N
        }
        return config;
    }

    private Map<String, Object> runGit(File workDir, List<String> command) throws Exception {
        Set<String> drivers;
        try {
            drivers = repositoryFilterDrivers(workDir);
        } catch (IOException ex) {
            return ToolResult.error(ex.getMessage());
        }
        if (!drivers.isEmpty()) {
            LOG.log(Level.FINE, "Turning off the filter drivers {0} of {1}", new Object[]{drivers, workDir});
        }
        return run(workDir, command, filterOverrides(drivers));
    }

    /**
     * Runs a Git command.
     *
     * @param config further configuration, after any of the environment
     */
    private static Map<String, Object> run(File workDir, List<String> command, Map<String, String> config)
            throws IOException, InterruptedException {
        ProcessBuilder pb = new ProcessBuilder(command);
        pb.directory(workDir);
        pb.redirectErrorStream(true);
        Map<String, String> environment = pb.environment();
        environment.put("GIT_OPTIONAL_LOCKS", "0"); // NOI18N
        environment.put("GIT_TERMINAL_PROMPT", "0"); // NOI18N
        if (!config.isEmpty()) {
            int count;
            try {
                count = Integer.parseInt(environment.getOrDefault("GIT_CONFIG_COUNT", "0")); // NOI18N
            } catch (NumberFormatException ex) {
                count = 0;
            }
            for (Map.Entry<String, String> entry : config.entrySet()) {
                environment.put("GIT_CONFIG_KEY_" + count, entry.getKey()); // NOI18N
                environment.put("GIT_CONFIG_VALUE_" + count, entry.getValue()); // NOI18N
                count++;
            }
            environment.put("GIT_CONFIG_COUNT", Integer.toString(count)); // NOI18N
        }
        Process proc = pb.start();
        StringBuilder output = new StringBuilder();
        Thread readerThread = new Thread(() -> {
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(proc.getInputStream(), StandardCharsets.UTF_8))) {
                char[] buffer = new char[4096];
                int count;
                boolean truncated = false;
                while ((count = reader.read(buffer)) != -1) {
                    int remaining = MAX_OUTPUT_CHARS - output.length();
                    if (remaining > 0) {
                        output.append(buffer, 0, Math.min(count, remaining));
                    }
                    if (count > remaining) {
                        truncated = true;
                    }
                }
                if (truncated) {
                    output.append("\n[...output truncated...]");
                }
            } catch (IOException ex) {
                LOG.log(Level.FINE, "Failed to read Git output", ex);
            }
        }, "ACP-Git-output");
        readerThread.setDaemon(true);
        readerThread.start();
        boolean finished;
        try {
            finished = proc.waitFor(30, TimeUnit.SECONDS);
            if (!finished) {
                destroyWithDescendants(proc);
                readerThread.join(1000);
                return ToolResult.error("Git command timed out");
            }
            readerThread.join(1000);
            if (readerThread.isAlive()) {
                // A child of Git holds the output open.
                proc.descendants().forEach(ProcessHandle::destroyForcibly);
                return ToolResult.error("Git output did not close");
            }
        } catch (InterruptedException ex) {
            destroyWithDescendants(proc);
            Thread.currentThread().interrupt();
            throw ex;
        }
        int exitCode = proc.exitValue();
        if (exitCode == 0) {
            return ToolResult.ok("output", output.toString(), "exitCode", exitCode);
        }
        Map<String, Object> error = ToolResult.error("Git exited with code " + exitCode);
        error.put("output", output.toString());
        error.put("exitCode", exitCode);
        return error;
    }
}
