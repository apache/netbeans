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

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.netbeans.modules.acp.mcp.spi.McpCallContext;
import org.netbeans.modules.acp.mcp.spi.McpToolProvider;
import org.netbeans.modules.acp.mcp.spi.ProjectPathGuard;
import org.netbeans.modules.acp.mcp.spi.ToolArguments;
import org.netbeans.modules.acp.mcp.spi.ToolResult;
import org.netbeans.modules.acp.mcp.tools.refactoring.RefactoringExecution;
import org.netbeans.modules.acp.mcp.tools.refactoring.UsageSources;
import org.netbeans.modules.refactoring.api.SingleCopyRefactoring;
import org.netbeans.modules.refactoring.api.MoveRefactoring;
import org.netbeans.modules.refactoring.api.RefactoringElement;
import org.netbeans.modules.refactoring.api.RenameRefactoring;
import org.netbeans.modules.refactoring.api.SafeDeleteRefactoring;
import org.openide.filesystems.FileObject;
import org.openide.util.Lookup;
import org.openide.util.lookup.Lookups;
import org.openide.util.lookup.ServiceProvider;


@ServiceProvider(service = McpToolProvider.class)
public final class RefactoringToolProvider implements McpToolProvider {

    @Override
    public boolean isEnabledByDefault() {
        return false;
    }

    @Override
    public List<McpToolDefinition> getTools(McpCallContext context) {
        List<McpToolDefinition> tools = new ArrayList<>();

        tools.add(new McpToolDefinition(
                "rename_file",
                "Rename a file, class, or package. For Java files, this performs a full refactoring: "
                + "renaming the class and updating all references across the project. "
                + "For other files, it renames the file.",
                Map.of(
                        "type", "object",
                        "properties", Map.of(
                                "filePath", Map.of("type", "string",
                                        "description", "Absolute path to the file or directory to rename"),
                                "newName", Map.of("type", "string",
                                        "description", "New name (without path or extension, e.g. 'MyNewClass')"),
                                "searchInComments", Map.of("type", "boolean",
                                        "description", "Also rename occurrences in comments and strings (default false)")
                        ),
                        "required", List.of("filePath", "newName")
                )
        ));

        tools.add(new McpToolDefinition(
                "move_refactor",
                "Move a file or class to a different directory/package. For Java files, this updates "
                + "all references (imports, fully qualified names) across the project.",
                Map.of(
                        "type", "object",
                        "properties", Map.of(
                                "filePath", Map.of("type", "string",
                                        "description", "Absolute path to the file to move"),
                                "targetDirectory", Map.of("type", "string",
                                        "description", "Absolute path to the target directory")
                        ),
                        "required", List.of("filePath", "targetDirectory")
                )
        ));

        tools.add(new McpToolDefinition(
                "safe_delete_file",
                "Safely delete a file or class after checking for usages. If usages are found, "
                + "the operation reports them instead of deleting. "
                + "For Java files, checks references across the project.",
                Map.of(
                        "type", "object",
                        "properties", Map.of(
                                "filePath", Map.of("type", "string",
                                        "description", "Absolute path to the file to delete"),
                                "checkInComments", Map.of("type", "boolean",
                                        "description", "Also check for usages in comments (default false)")
                        ),
                        "required", List.of("filePath")
                )
        ));

        tools.add(new McpToolDefinition(
                "find_file_usages",
                "Find all usages/references of a file or class across the project. "
                + "Returns a list of files and locations where the element is referenced.",
                Map.of(
                        "type", "object",
                        "properties", Map.of(
                                "filePath", Map.of("type", "string",
                                        "description", "Absolute path to the file to find usages of"),
                                "searchInComments", Map.of("type", "boolean",
                                        "description", "Also search in comments and strings (default false)")
                        ),
                        "required", List.of("filePath")
                )
        ));

        tools.add(new McpToolDefinition(
                "copy_class",
                "Copy a file or class to a new name and/or directory. For Java files, this updates "
                + "the class name, package declaration, and import statements in the copy.",
                Map.of(
                        "type", "object",
                        "properties", Map.of(
                                "filePath", Map.of("type", "string",
                                        "description", "Absolute path to the file to copy"),
                                "newName", Map.of("type", "string",
                                        "description", "New name for the copy (without extension, e.g. 'MyNewClass')"),
                                "targetDirectory", Map.of("type", "string",
                                        "description", "Absolute path to the target directory (defaults to same directory)")
                        ),
                        "required", List.of("filePath", "newName")
                )
        ));

        return tools;
    }

    @Override
    public Map<String, Object> executeTool(String name, Map<String, Object> arguments, McpCallContext context)
            throws Exception {
        return switch (name) {
            case "rename_file" -> doRename(arguments, context);
            case "move_refactor" -> doMove(arguments, context);
            case "safe_delete_file" -> doSafeDelete(arguments, context);
            case "find_file_usages" -> doFindUsages(arguments, context);
            case "copy_class" -> doCopy(arguments, context);
            default -> throw new IllegalArgumentException("Unknown tool: " + name);
        };
    }

    private Map<String, Object> doRename(Map<String, Object> args, McpCallContext context) throws Exception {
        String filePath = ToolArguments.requireString(args, "filePath");
        String newName = plainName(args);
        Found found = find(context, true, filePath);
        if (found.error() != null) {
            return found.error();
        }
        FileObject fo = found.file();

        RenameRefactoring refactoring = new RenameRefactoring(Lookups.singleton(fo));
        refactoring.setNewName(newName);
        refactoring.setSearchInComments(ToolArguments.flag(args, "searchInComments"));

        return RefactoringExecution.execute(refactoring, context,
                "Rename " + fo.getNameExt() + " to " + newName);
    }

    private Map<String, Object> doMove(Map<String, Object> args, McpCallContext context) throws Exception {
        String filePath = ToolArguments.requireString(args, "filePath");
        String targetDir = ToolArguments.requireString(args, "targetDirectory");
        Found found = find(context, true, filePath, targetDir);
        if (found.error() != null) {
            return found.error();
        }
        FileObject fo = found.file();
        FileObject target = RefactoringExecution.fileObject(targetDir, context);
        if (target == null || !target.isFolder()) {
            return ToolResult.error("Target directory not found: " + targetDir);
        }

        MoveRefactoring refactoring = new MoveRefactoring(Lookups.singleton(fo));
        refactoring.setTarget(Lookups.singleton(target.toURL()));

        return RefactoringExecution.execute(refactoring, context, "Move " + fo.getNameExt());
    }

    private Map<String, Object> doSafeDelete(Map<String, Object> args, McpCallContext context) throws Exception {
        String filePath = ToolArguments.requireString(args, "filePath");
        Found found = find(context, true, filePath);
        if (found.error() != null) {
            return found.error();
        }
        FileObject fo = found.file();

        SafeDeleteRefactoring refactoring = new SafeDeleteRefactoring(Lookups.singleton(fo));
        refactoring.setCheckInComments(ToolArguments.flag(args, "checkInComments"));

        RefactoringExecution.Prepared prepared = RefactoringExecution.prepare(refactoring,
                "Safe Delete " + fo.getNameExt());
        if (prepared.error() != null) {
            return prepared.error();
        }

        String targetPath = RefactoringExecution.path(fo);
        List<Map<String, Object>> usageDetails = new ArrayList<>();
        int outsideUsages = 0;
        for (RefactoringElement elem : prepared.session().getRefactoringElements()) {
            String elemPath = RefactoringExecution.path(elem.getParentFile());
            if (elemPath == null || elemPath.equals(targetPath)
                    || elemPath.startsWith(targetPath + File.separator)) {
                continue; // deleted with it
            }
            if (!ProjectPathGuard.isAllowed(elemPath, context)) {
                outsideUsages++;
                continue;
            }
            Map<String, Object> detail = new LinkedHashMap<>();
            detail.put("file", elemPath);
            detail.put("description", RefactoringExecution.plainText(elem.getDisplayText()));
            usageDetails.add(detail);
        }

        // Java Safe Delete reports references as nonfatal problems from a separate usage session.
        if (prepared.problems() != null || !usageDetails.isEmpty() || outsideUsages > 0) {
            Map<String, Object> blocked = ToolResult.ok("deleted", false);
            if (!usageDetails.isEmpty()) {
                blocked.put("usages", usageDetails);
                blocked.put("usageCount", usageDetails.size());
            }
            if (outsideUsages > 0) {
                blocked.put("outsideCount", outsideUsages);
            }
            if (!prepared.warnings().isEmpty()) {
                blocked.put("warnings", prepared.warnings());
            }
            return blocked;
        }

        RefactoringExecution.Result rr = RefactoringExecution.commit(prepared, context);
        if (rr.error() != null) {
            return rr.error();
        }
        Map<String, Object> out = ToolResult.ok("deleted", true);
        if (!rr.warnings().isEmpty()) {
            out.put("warnings", rr.warnings());
        }
        return out;
    }

    private Map<String, Object> doFindUsages(Map<String, Object> args, McpCallContext context) throws Exception {
        String filePath = ToolArguments.requireString(args, "filePath");
        Found found = find(context, false, filePath);
        if (found.error() != null) {
            return found.error();
        }
        FileObject fo = found.file();
        return RefactoringExecution.findUsages(usageSources(fo), ToolArguments.flag(args, "searchInComments"),
                context, "Find Usages of " + fo.getNameExt());
    }

    private static List<Lookup> usageSources(FileObject file) throws IOException {
        List<Lookup> sources = new ArrayList<>();
        sources.add(Lookups.singleton(file));
        for (UsageSources language : Lookup.getDefault().lookupAll(UsageSources.class)) {
            sources.addAll(language.of(file));
        }
        return sources;
    }

    private Map<String, Object> doCopy(Map<String, Object> args, McpCallContext context) throws Exception {
        String filePath = ToolArguments.requireString(args, "filePath");
        String newName = plainName(args);
        String targetDir = ToolArguments.string(args, "targetDirectory");
        Found found = find(context, true, filePath, targetDir);
        if (found.error() != null) {
            return found.error();
        }
        FileObject fo = found.file();
        FileObject target = targetDir != null ? RefactoringExecution.fileObject(targetDir, context) : fo.getParent();
        if (target == null || !target.isFolder()) {
            return ToolResult.error("Target directory not found");
        }

        SingleCopyRefactoring refactoring = new SingleCopyRefactoring(Lookups.singleton(fo));
        refactoring.setNewName(newName);
        refactoring.setTarget(Lookups.singleton(target.toURL()));

        RefactoringExecution.Result rr = RefactoringExecution.prepareAndCommit(refactoring, context,
                "Copy " + fo.getNameExt() + " as " + newName);
        if (rr.error() != null) {
            return rr.error();
        }

        String newFile = fo.getExt().isEmpty() ? newName : newName + "." + fo.getExt();
        Map<String, Object> out = ToolResult.ok("newFile",
                new File(RefactoringExecution.path(target), newFile).getAbsolutePath());
        if (!rr.warnings().isEmpty()) {
            out.put("warnings", rr.warnings());
        }
        return out;
    }

    /** The new name of a file: a name only, so that it stays in its folder. */
    /** The existing file a tool works on, or the error to answer with. */
    private record Found(FileObject file, Map<String, Object> error) {
    }

    /**
     * Checks that the client may reach the paths, then finds the file at the
     * first one.
     *
     * @param change whether the tool changes them: they may then not be in a Git directory
     */
    private static Found find(McpCallContext context, boolean change, String filePath, String... others) {
        String[] paths = new String[others.length + 1];
        paths[0] = filePath;
        System.arraycopy(others, 0, paths, 1, others.length);
        Map<String, Object> guardError = change ? ProjectPathGuard.requireChangeable(context, paths)
                : ProjectPathGuard.requireAllowed(context, paths);
        if (guardError != null) {
            return new Found(null, guardError);
        }
        FileObject fo = RefactoringExecution.fileObject(filePath, context);
        return fo == null ? new Found(null, ToolResult.error("File not found: " + filePath)) : new Found(fo, null);
    }

    private static String plainName(Map<String, Object> args) {
        String newName = ToolArguments.requireString(args, "newName");
        if (newName.contains("/") || newName.contains("\\") || newName.equals(".") || newName.equals("..")
                || newName.startsWith("-") || newName.equalsIgnoreCase(".git")) { // NOI18N
            throw new IllegalArgumentException("newName must be a name, without a folder: " + newName);
        }
        return newName;
    }
}
