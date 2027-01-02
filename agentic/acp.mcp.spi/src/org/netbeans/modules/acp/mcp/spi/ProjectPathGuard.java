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
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.netbeans.api.project.Project;
import org.netbeans.api.project.ui.OpenProjects;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;

/**
 * The bounds of a client's tools, from its {@link McpCallContext}: a path is
 * allowed when it lies in an open project and, if the client has a workspace,
 * inside that folder; or inside one of the context's
 * {@linkplain McpCallContext#allowedWrites() allowed folders}. Paths are
 * compared after resolving symbolic links, so a link does not lead outside.
 */
public final class ProjectPathGuard {

    private ProjectPathGuard() {
    }

    /**
     * The open projects of the client: those in its workspace or in one of its
     * allowed folders, or containing one of them (the folder is part of a
     * project); all of them without a workspace.
     */
    public static List<Project> openProjects(McpCallContext context) {
        List<Path> folders = new ArrayList<>();
        if (context.workspace() != null) {
            folders.add(canonical(context.workspace()));
            for (Path folder : context.allowedWrites()) {
                folders.add(canonical(folder));
            }
        }
        List<Project> projects = new ArrayList<>();
        for (Project p : OpenProjects.getDefault().getOpenProjects()) {
            Path dir = projectDirectory(p);
            if (folders.isEmpty() || dir != null && overlapsAny(dir, folders)) {
                projects.add(p);
            }
        }
        return projects;
    }

    private static boolean overlapsAny(Path dir, List<Path> folders) {
        for (Path folder : folders) {
            if (dir.startsWith(folder) || folder.startsWith(dir)) {
                return true;
            }
        }
        return false;
    }

    /**
     * The file a client means by a path: a relative path lies in the client's
     * workspace, not in the IDE's working folder. Tools use this file, the one
     * {@link #isAllowed} checks. {@code ..} is resolved as
     * {@link FileUtil#normalizeFile} does, and symbolic links are kept.
     *
     * @return the absolute file, or {@code null} for a blank path, or a
     *         relative one when the client has no workspace
     */
    public static File resolve(String path, McpCallContext context) {
        if (path == null || path.isBlank()) {
            return null;
        }
        File file;
        try {
            file = new File(path);
            if (!file.isAbsolute()) {
                if (context.workspace() == null) {
                    return null;
                }
                file = context.workspace().resolve(path).toFile();
            }
            return FileUtil.normalizeFile(file);
        } catch (RuntimeException e) {
            return null;
        }
    }

    /**
     * Whether the client's tools may read or change the file or folder at
     * {@code path}, {@linkplain #resolve resolved} for the client.
     */
    public static boolean isAllowed(String path, McpCallContext context) {
        File file = resolve(path, context);
        if (file == null) {
            return false;
        }
        Path canonical;
        try {
            canonical = file.getCanonicalFile().toPath();
        } catch (IOException | RuntimeException e) {
            return false;
        }
        for (Path folder : allowedFolders(context)) {
            if (canonical.startsWith(folder)) {
                return true;
            }
        }
        return false;
    }

    /**
     * The folders the client's tools may reach, {@linkplain #canonical
     * canonical}: its allowed folders, and its open projects, each limited to
     * its workspace if it has one (a project in the workspace, or the
     * workspace when it lies in a project). {@link #isAllowed} accepts exactly
     * the paths in these folders.
     */
    public static List<Path> allowedFolders(McpCallContext context) {
        List<Path> folders = new ArrayList<>();
        for (Path folder : context.allowedWrites()) {
            folders.add(canonical(folder));
        }
        Path workspace = context.workspace() == null ? null : canonical(context.workspace());
        for (Project p : openProjects(context)) {
            Path dir = projectDirectory(p);
            if (dir == null) {
                continue;
            }
            if (workspace == null || dir.startsWith(workspace)) {
                folders.add(dir);
            } else if (workspace.startsWith(dir)) {
                folders.add(workspace);
            }
        }
        return folders;
    }

    /**
     * Checks that the client may reach all given paths; blank ones are skipped.
     *
     * @return an error result for the first path that fails, or {@code null} if all pass
     */
    public static Map<String, Object> requireAllowed(McpCallContext context, String... paths) {
        for (String path : paths) {
            if (path != null && !path.isBlank() && !isAllowed(path, context)) {
                return outsideError(path, context);
            }
        }
        return null;
    }

    /**
     * Checks that the client's tools may change all given paths: that they may
     * reach them, and that none is in a Git directory. Blank ones are skipped.
     *
     * @return an error result for the first path that fails, or {@code null} if all pass
     */
    public static Map<String, Object> requireChangeable(McpCallContext context, String... paths) {
        Map<String, Object> outside = requireAllowed(context, paths);
        if (outside != null) {
            return outside;
        }
        for (String path : paths) {
            if (path != null && !path.isBlank() && isInGitDirectory(resolve(path, context))) {
                return gitDirectoryError(path);
            }
        }
        return null;
    }

    /**
     * Whether the file is in a Git directory, where Git runs hooks and reads
     * its configuration: tools change nothing there. That is any path, once
     * links are resolved, with a part named {@code .git} in any case, whether
     * a folder or the file that points to one, or within a folder holding a
     * repository's {@code HEAD}, {@code objects} and {@code refs}, such as a
     * bare repository or the Git directory of a submodule.
     */
    public static boolean isInGitDirectory(File file) {
        if (file == null) {
            return false;
        }
        Path path;
        try {
            path = file.getCanonicalFile().toPath();
        } catch (IOException | RuntimeException ex) {
            return true; // in doubt
        }
        for (Path name : path) {
            if (name.toString().equalsIgnoreCase(".git")) { // NOI18N
                return true;
            }
        }
        for (Path folder = path; folder != null; folder = folder.getParent()) {
            if (Files.isRegularFile(folder.resolve("HEAD"), LinkOption.NOFOLLOW_LINKS) // NOI18N
                    && Files.isDirectory(folder.resolve("objects"), LinkOption.NOFOLLOW_LINKS) // NOI18N
                    && Files.isDirectory(folder.resolve("refs"), LinkOption.NOFOLLOW_LINKS)) { // NOI18N
                return true;
            }
        }
        return false;
    }

    /** The error result for a path in a Git directory. */
    public static Map<String, Object> gitDirectoryError(String path) {
        return ToolResult.error("Changing files in a Git directory is not allowed: " + path);
    }

    /** The error result for a path the client may not reach. */
    public static Map<String, Object> outsideError(String path, McpCallContext context) {
        if (context.workspace() == null) {
            return ToolResult.error("Path is outside any open project: " + path);
        }
        return ToolResult.error("Path is outside the open projects in " + context.workspace() + ": " + path);
    }

    private static Path projectDirectory(Project p) {
        FileObject fo = p.getProjectDirectory();
        File dir = fo == null ? null : FileUtil.toFile(fo);
        return dir == null ? null : canonical(dir.toPath());
    }

    /** The path with its links resolved, or made absolute and normalized if it cannot be. */
    public static Path canonical(Path path) {
        try {
            return path.toFile().getCanonicalFile().toPath();
        } catch (IOException ex) {
            return path.toAbsolutePath().normalize();
        }
    }
}
