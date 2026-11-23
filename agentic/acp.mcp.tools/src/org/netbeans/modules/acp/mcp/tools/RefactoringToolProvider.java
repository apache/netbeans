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
import java.net.MalformedURLException;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.logging.Level;
import java.util.logging.Logger;
import javax.lang.model.element.TypeElement;
import org.netbeans.api.java.source.JavaSource;
import org.netbeans.api.java.source.TreePathHandle;
import org.netbeans.modules.acp.mcp.spi.McpCallContext;
import org.netbeans.modules.acp.mcp.spi.McpToolProvider;
import org.netbeans.modules.acp.mcp.spi.ProjectPathGuard;
import org.netbeans.modules.acp.mcp.spi.ToolResult;
import org.netbeans.modules.acp.mcp.tools.refactoring.RefactoringExecution;
import org.netbeans.modules.refactoring.api.SingleCopyRefactoring;
import org.netbeans.modules.refactoring.api.MoveRefactoring;
import org.netbeans.modules.refactoring.api.Problem;
import org.netbeans.modules.refactoring.api.RefactoringElement;
import org.netbeans.modules.refactoring.api.RefactoringSession;
import org.netbeans.modules.refactoring.api.RenameRefactoring;
import org.netbeans.modules.refactoring.api.SafeDeleteRefactoring;
import org.netbeans.modules.refactoring.api.WhereUsedQuery;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;
import org.openide.util.Lookup;
import org.openide.util.lookup.Lookups;
import org.openide.util.lookup.ServiceProvider;

import static org.netbeans.modules.acp.mcp.tools.refactoring.RefactoringExecution.collectProblems;
import static org.netbeans.modules.acp.mcp.tools.refactoring.RefactoringExecution.collectWarnings;
import static org.netbeans.modules.acp.mcp.tools.refactoring.RefactoringExecution.hasFatalProblem;

@ServiceProvider(service = McpToolProvider.class)
public final class RefactoringToolProvider implements McpToolProvider {

    private static final Logger LOG = Logger.getLogger(RefactoringToolProvider.class.getName());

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
        LOG.log(Level.FINE, "Executing refactoring tool: {0}", name);
        Map<String, Object> result = switch (name) {
            case "rename_file" -> doRename(arguments, context);
            case "move_refactor" -> doMove(arguments, context);
            case "safe_delete_file" -> doSafeDelete(arguments, context);
            case "find_file_usages" -> doFindUsages(arguments, context);
            case "copy_class" -> doCopy(arguments, context);
            default -> throw new IllegalArgumentException("Unknown tool: " + name);
        };
        if ("error".equals(result.get("status"))) {
            LOG.log(Level.WARNING, "Refactoring tool {0} failed: {1}", new Object[]{name, result.get("message")});
        } else {
            LOG.log(Level.FINE, "Refactoring tool {0} succeeded", name);
        }
        return result;
    }

    private Map<String, Object> doRename(Map<String, Object> args, McpCallContext context) throws Exception {
        String filePath = requireString(args, "filePath");
        String newName = requireString(args, "newName");
        if (filePath == null) {
            return ToolResult.error("filePath is required");
        }
        if (newName == null) {
            return ToolResult.error("newName is required");
        }
        Map<String, Object> guardError = ProjectPathGuard.requireAllowed(context, filePath);
        if (guardError != null) {
            return guardError;
        }
        FileObject fo = resolveFileObject(filePath);
        if (fo == null) {
            return ToolResult.error("File not found: " + filePath);
        }

        boolean searchComments = Boolean.TRUE.equals(args.get("searchInComments"));

        Lookup lkp = Lookups.singleton(fo);
        RenameRefactoring refactoring = new RenameRefactoring(lkp);
        refactoring.setNewName(newName);
        refactoring.setSearchInComments(searchComments);

        return RefactoringExecution.execute(refactoring, context,
                "Rename " + fo.getNameExt() + " to " + newName);
    }

    private Map<String, Object> doMove(Map<String, Object> args, McpCallContext context) throws Exception {
        String filePath = requireString(args, "filePath");
        String targetDir = requireString(args, "targetDirectory");
        if (filePath == null) {
            return ToolResult.error("filePath is required");
        }
        if (targetDir == null) {
            return ToolResult.error("targetDirectory is required");
        }
        Map<String, Object> guardError = ProjectPathGuard.requireAllowed(context, filePath, targetDir);
        if (guardError != null) {
            return guardError;
        }
        FileObject fo = resolveFileObject(filePath);
        if (fo == null) {
            return ToolResult.error("File not found: " + filePath);
        }
        File target = new File(targetDir);
        if (!target.isDirectory()) {
            return ToolResult.error("Target directory not found: " + targetDir);
        }

        URL targetUrl;
        try {
            targetUrl = target.toURI().toURL();
        } catch (MalformedURLException ex) {
            return ToolResult.error("Invalid target directory path");
        }

        Lookup lkp = Lookups.singleton(fo);
        MoveRefactoring refactoring = new MoveRefactoring(lkp);
        refactoring.setTarget(Lookups.singleton(targetUrl));

        return RefactoringExecution.execute(refactoring, context, "Move " + fo.getNameExt());
    }

    private Map<String, Object> doSafeDelete(Map<String, Object> args, McpCallContext context) throws Exception {
        String filePath = requireString(args, "filePath");
        if (filePath == null) {
            return ToolResult.error("filePath is required");
        }
        Map<String, Object> guardError = ProjectPathGuard.requireAllowed(context, filePath);
        if (guardError != null) {
            return guardError;
        }
        FileObject fo = resolveFileObject(filePath);
        if (fo == null) {
            return ToolResult.error("File not found: " + filePath);
        }

        boolean checkComments = Boolean.TRUE.equals(args.get("checkInComments"));

        Lookup lkp = Lookups.singleton(fo);
        SafeDeleteRefactoring refactoring = new SafeDeleteRefactoring(lkp);
        refactoring.setCheckInComments(checkComments);

        Problem preCheck = refactoring.preCheck();
        String preCheckMsg = collectProblems(preCheck);
        if (hasFatalProblem(preCheck)) {
            return ToolResult.error("Pre-check failed: " + preCheckMsg);
        }

        Problem paramCheck = refactoring.checkParameters();
        String paramCheckMsg = collectProblems(paramCheck);
        if (hasFatalProblem(paramCheck)) {
            return ToolResult.error("Parameter check failed: " + paramCheckMsg);
        }

        RefactoringSession session = RefactoringSession.create("Safe Delete " + fo.getNameExt());
        Problem prepare = refactoring.prepare(session);
        String prepareMsg = collectProblems(prepare);
        if (hasFatalProblem(prepare)) {
            return ToolResult.error("Prepare failed: " + prepareMsg);
        }

        Collection<RefactoringElement> elements = session.getRefactoringElements();
        File targetFile = FileUtil.toFile(fo);
        String targetPath = targetFile != null ? targetFile.getAbsolutePath() : fo.getPath();

        List<Map<String, Object>> usageDetails = new ArrayList<>();
        for (RefactoringElement elem : elements) {
            FileObject parent = elem.getParentFile();
            if (parent == null) {
                continue;
            }
            File f = FileUtil.toFile(parent);
            String elemPath = f != null ? f.getAbsolutePath() : parent.getPath();
            if (elemPath.equals(targetPath)) {
                continue;
            }
            Map<String, Object> detail = new LinkedHashMap<>();
            detail.put("file", elemPath);
            detail.put("description", elem.getDisplayText().replaceAll("<[^>]+>", ""));
            usageDetails.add(detail);
        }

        List<String> warnings = collectWarnings(preCheckMsg, paramCheckMsg, prepareMsg);
        // Java Safe Delete reports references as nonfatal problems from a separate usage session.
        if (prepare != null || !usageDetails.isEmpty()) {
            Map<String, Object> blocked = ToolResult.ok("deleted", false);
            if (!usageDetails.isEmpty()) {
                blocked.put("usages", usageDetails);
                blocked.put("usageCount", usageDetails.size());
            }
            if (!warnings.isEmpty()) {
                blocked.put("warnings", warnings);
            }
            return blocked;
        }

        Map<String, Object> outside = RefactoringExecution.outsideFilesError(
                elements.stream().map(RefactoringElement::getParentFile).filter(Objects::nonNull)
                        .map(parent -> {
                            File f = FileUtil.toFile(parent);
                            return f != null ? f.getAbsolutePath() : parent.getPath();
                        }).toList(), context);
        if (outside != null) {
            return outside;
        }
        Problem result = session.doRefactoring(true);
        if (hasFatalProblem(result)) {
            return ToolResult.error("Refactoring failed: " + collectProblems(result));
        }

        Map<String, Object> out = ToolResult.ok("deleted", true);
        if (!warnings.isEmpty()) {
            out.put("warnings", warnings);
        }
        return out;
    }

    private Map<String, Object> doFindUsages(Map<String, Object> args, McpCallContext context) throws Exception {
        String filePath = requireString(args, "filePath");
        if (filePath == null) {
            return ToolResult.error("filePath is required");
        }
        Map<String, Object> guardError = ProjectPathGuard.requireAllowed(context, filePath);
        if (guardError != null) {
            return guardError;
        }
        FileObject fo = resolveFileObject(filePath);
        if (fo == null) {
            return ToolResult.error("File not found: " + filePath);
        }

        boolean searchComments = Boolean.TRUE.equals(args.get("searchInComments"));

        List<RefactoringElement> elements = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        for (Lookup source : usageSources(fo)) {
            WhereUsedQuery query = new WhereUsedQuery(source);
            query.putValue(WhereUsedQuery.SEARCH_IN_COMMENTS, searchComments);
            query.putValue(WhereUsedQuery.FIND_REFERENCES, true);

            Problem preCheck = query.preCheck();
            String preCheckMsg = collectProblems(preCheck);
            if (hasFatalProblem(preCheck)) {
                return ToolResult.error("Pre-check failed: " + preCheckMsg);
            }

            RefactoringSession session = RefactoringSession.create("Find Usages of " + fo.getNameExt());
            Problem prepare = query.prepare(session);
            String prepareMsg = collectProblems(prepare);
            if (hasFatalProblem(prepare)) {
                return ToolResult.error("Prepare failed: " + prepareMsg);
            }
            warnings.addAll(collectWarnings(preCheckMsg, prepareMsg));
            elements.addAll(session.getRefactoringElements());
        }

        LinkedHashSet<Map<String, Object>> usages = new LinkedHashSet<>();
        for (RefactoringElement elem : elements) {
            Map<String, Object> usage = new LinkedHashMap<>();
            FileObject parent = elem.getParentFile();
            if (parent != null) {
                File f = FileUtil.toFile(parent);
                usage.put("file", f != null ? f.getAbsolutePath() : parent.getPath());
            }
            usage.put("text", elem.getText());
            usage.put("displayText", elem.getDisplayText()
                    .replaceAll("<[^>]+>", ""));
            if (elem.getPosition() != null) {
                try {
                    usage.put("startOffset", elem.getPosition().getBegin().getOffset());
                    usage.put("endOffset", elem.getPosition().getEnd().getOffset());
                } catch (Exception ex) {
                    LOG.log(Level.FINE, "Could not get position bounds", ex);
                }
            }
            usages.add(usage);
        }

        Map<String, Object> result = ToolResult.ok("usages", List.copyOf(usages), "usageCount", usages.size());
        if (!warnings.isEmpty()) {
            result.put("warnings", warnings);
        }
        return result;
    }

    private static List<Lookup> usageSources(FileObject file) throws IOException {
        List<Lookup> sources = new ArrayList<>();
        sources.add(Lookups.singleton(file));
        if (!"text/x-java".equals(file.getMIMEType()) && !"java".equals(file.getExt())) {
            return sources;
        }

        JavaSource javaSource = JavaSource.forFileObject(file);
        if (javaSource == null) {
            throw new IOException("Could not analyze Java source: " + file.getPath());
        }
        javaSource.runUserActionTask(controller -> {
            if (controller.toPhase(JavaSource.Phase.RESOLVED).compareTo(JavaSource.Phase.RESOLVED) < 0) {
                throw new IOException("Could not resolve Java source: " + file.getPath());
            }
            List<? extends TypeElement> types = controller.getTopLevelElements();
            if (types == null) {
                throw new IOException("Could not resolve Java source: " + file.getPath());
            }
            for (TypeElement type : types) {
                sources.add(Lookups.singleton(
                        TreePathHandle.create(controller.getTrees().getPath(type), controller)));
            }
        }, true);
        return sources;
    }

    private Map<String, Object> doCopy(Map<String, Object> args, McpCallContext context) throws Exception {
        String filePath = requireString(args, "filePath");
        String newName = requireString(args, "newName");
        if (filePath == null) {
            return ToolResult.error("filePath is required");
        }
        if (newName == null) {
            return ToolResult.error("newName is required");
        }
        Map<String, Object> guardError = ProjectPathGuard.requireAllowed(context, filePath);
        if (guardError != null) {
            return guardError;
        }
        FileObject fo = resolveFileObject(filePath);
        if (fo == null) {
            return ToolResult.error("File not found: " + filePath);
        }

        String targetDir = (String) args.get("targetDirectory");
        File target;
        if (targetDir != null && !targetDir.isBlank()) {
            Map<String, Object> targetGuardError = ProjectPathGuard.requireAllowed(context, targetDir);
            if (targetGuardError != null) {
                return targetGuardError;
            }
            target = new File(targetDir);
        } else {
            target = FileUtil.toFile(fo.getParent());
        }
        if (target == null || !target.isDirectory()) {
            return ToolResult.error("Target directory not found");
        }

        URL targetUrl;
        try {
            targetUrl = target.toURI().toURL();
        } catch (MalformedURLException ex) {
            return ToolResult.error("Invalid target directory path");
        }

        Lookup lkp = Lookups.singleton(fo);
        SingleCopyRefactoring refactoring = new SingleCopyRefactoring(lkp);
        refactoring.setNewName(newName);
        refactoring.setTarget(Lookups.singleton(targetUrl));

        RefactoringExecution.Result rr = RefactoringExecution.run(refactoring, context,
                "Copy " + fo.getNameExt() + " as " + newName);
        if (rr.error() != null) {
            return rr.error();
        }

        String newFilePath = new File(target, newName + "." + fo.getExt()).getAbsolutePath();
        Map<String, Object> out = ToolResult.ok("newFile", newFilePath);
        if (!rr.warnings().isEmpty()) {
            out.put("warnings", rr.warnings());
        }
        return out;
    }

    private static String requireString(Map<String, Object> args, String key) {
        String value = (String) args.get(key);
        return (value != null && !value.isBlank()) ? value : null;
    }

    private static FileObject resolveFileObject(String path) {
        File file = new File(path);
        if (!file.exists()) {
            return null;
        }
        return FileUtil.toFileObject(FileUtil.normalizeFile(file));
    }

}
