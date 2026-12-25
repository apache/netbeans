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

    /** Whether the client's tools may read or change the file or folder at {@code path}. */
    public static boolean isAllowed(String path, McpCallContext context) {
        if (path == null || path.isBlank()) {
            return false;
        }
        Path canonical;
        try {
            canonical = new File(path).getCanonicalFile().toPath();
        } catch (IOException | RuntimeException e) {
            return false;
        }
        for (Path folder : context.allowedWrites()) {
            if (canonical.startsWith(canonical(folder))) {
                return true;
            }
        }
        if (context.workspace() != null && !canonical.startsWith(canonical(context.workspace()))) {
            return false;
        }
        for (Project p : OpenProjects.getDefault().getOpenProjects()) {
            Path dir = projectDirectory(p);
            if (dir != null && canonical.startsWith(dir)) {
                return true;
            }
        }
        return false;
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

    private static Path canonical(Path path) {
        try {
            return path.toFile().getCanonicalFile().toPath();
        } catch (IOException ex) {
            return path.toAbsolutePath().normalize();
        }
    }
}
