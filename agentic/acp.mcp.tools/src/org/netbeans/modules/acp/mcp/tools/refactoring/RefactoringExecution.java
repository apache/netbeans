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
package org.netbeans.modules.acp.mcp.tools.refactoring;

import java.io.File;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.netbeans.modules.acp.mcp.spi.McpCallContext;
import org.netbeans.modules.acp.mcp.spi.ProjectPathGuard;
import org.netbeans.modules.acp.mcp.spi.ToolResult;
import org.netbeans.modules.refactoring.api.AbstractRefactoring;
import org.netbeans.modules.refactoring.api.Problem;
import org.netbeans.modules.refactoring.api.RefactoringElement;
import org.netbeans.modules.refactoring.api.RefactoringSession;
import org.netbeans.modules.refactoring.api.WhereUsedQuery;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;
import org.openide.text.PositionBounds;
import org.openide.util.Lookup;

/**
 * Runs refactorings for the MCP tools: the checks, the preparation, the
 * guard that no file outside the client's bounds changes, and the change,
 * undone if it fails part way.
 */
public final class RefactoringExecution {

    /** The most usages a search returns; more are counted, not listed. */
    public static final int MAX_USAGES = 1000;

    private static final Logger LOG = Logger.getLogger(RefactoringExecution.class.getName());

    private RefactoringExecution() {
    }

    /**
     * Executes a refactoring through the standard preCheck/paramCheck/prepare/doRefactoring
     * pipeline and returns affected files with any non-fatal warnings. Nothing is
     * changed if the refactoring would change a file the client may not reach.
     */
    public static Map<String, Object> execute(AbstractRefactoring refactoring, McpCallContext context,
            String sessionName) {
        Result rr = prepareAndCommit(refactoring, context, sessionName);
        if (rr.error != null) {
            return rr.error;
        }

        Map<String, Object> out = ToolResult.ok("affectedFiles", rr.affectedFiles,
                "affectedCount", rr.affectedFiles.size());
        if (!rr.warnings.isEmpty()) {
            out.put("warnings", rr.warnings);
        }
        return out;
    }

    /**
     * {@linkplain #prepare Prepares} and {@linkplain #commit commits} a
     * refactoring, for a tool that builds its own answer from the result;
     * {@link #execute} answers with the changed files.
     */
    public static Result prepareAndCommit(AbstractRefactoring refactoring, McpCallContext context, String sessionName) {
        Prepared prepared = prepare(refactoring, sessionName);
        if (prepared.error() != null) {
            return new Result(prepared.error(), List.of(), List.of());
        }
        return commit(prepared, context);
    }

    public record Result(Map<String, Object> error, List<String> affectedFiles, List<String> warnings) {

        private static Result fail(String message) {
            return new Result(ToolResult.error(message), List.of(), List.of());
        }
    }

    /**
     * A refactoring checked and prepared, not yet done.
     *
     * @param session  its elements
     * @param problems the non-fatal problems of the preparation, or {@code null}
     * @param warnings the non-fatal problems of every step
     * @param error    the error result if a step failed: then nothing else is set
     */
    public record Prepared(RefactoringSession session, Problem problems, List<String> warnings,
            Map<String, Object> error) {

        private static Prepared fail(String message) {
            return new Prepared(null, null, List.of(), ToolResult.error(message));
        }
    }

    /** Checks the refactoring and its parameters, and prepares it in a new session. */
    public static Prepared prepare(AbstractRefactoring refactoring, String sessionName) {
        Problem preCheck = refactoring.preCheck();
        String preCheckMsg = collectProblems(preCheck);
        if (hasFatalProblem(preCheck)) {
            return Prepared.fail("Pre-check failed: " + preCheckMsg);
        }

        Problem paramCheck = refactoring.checkParameters();
        String paramCheckMsg = collectProblems(paramCheck);
        if (hasFatalProblem(paramCheck)) {
            return Prepared.fail("Parameter check failed: " + paramCheckMsg);
        }

        RefactoringSession session = RefactoringSession.create(sessionName);
        Problem prepare = refactoring.prepare(session);
        String prepareMsg = collectProblems(prepare);
        if (hasFatalProblem(prepare)) {
            return Prepared.fail("Prepare failed: " + prepareMsg);
        }
        return new Prepared(session, prepare, collectWarnings(preCheckMsg, paramCheckMsg, prepareMsg), null);
    }

    /**
     * Does a prepared refactoring, unless it would change a file outside the
     * client's bounds or in a Git directory. If it fails part way, the changes
     * made are undone.
     */
    public static Result commit(Prepared prepared, McpCallContext context) {
        RefactoringSession session = prepared.session();
        List<String> affectedFiles = collectAffectedFiles(session.getRefactoringElements());
        Map<String, Object> outside = outsideFilesError(affectedFiles, context);
        if (outside != null) {
            return new Result(outside, List.of(), List.of());
        }
        for (String file : affectedFiles) {
            if (ProjectPathGuard.isInGitDirectory(new File(file))) {
                return new Result(ProjectPathGuard.gitDirectoryError(file), List.of(), List.of());
            }
        }

        Problem result = session.doRefactoring(true);
        if (hasFatalProblem(result)) {
            String failure = "Refactoring failed: " + collectProblems(result);
            Problem undo;
            try {
                undo = session.undoRefactoring(true);
            } catch (RuntimeException ex) {
                LOG.log(Level.WARNING, "Could not undo a failed refactoring", ex);
                return Result.fail(failure + ". Undoing its changes failed too: " + ex);
            }
            return Result.fail(hasFatalProblem(undo)
                    ? failure + ". Undoing its changes failed too: " + collectProblems(undo)
                    : failure + ". Its changes were undone.");
        }

        List<String> warnings = new ArrayList<>(prepared.warnings());
        warnings.addAll(collectWarnings(collectProblems(result)));
        return new Result(null, affectedFiles, warnings);
    }

    /**
     * Finds the usages of the elements of the sources. Usages in files the
     * client may not reach are counted under {@code "outsideCount"}, not
     * listed; at most {@link #MAX_USAGES} are listed, with {@code "truncated"}.
     */
    public static Map<String, Object> findUsages(List<Lookup> sources, boolean searchInComments,
            McpCallContext context, String sessionName) {
        LinkedHashSet<Map<String, Object>> usages = new LinkedHashSet<>();
        List<String> warnings = new ArrayList<>();
        int outside = 0;
        for (Lookup source : sources) {
            WhereUsedQuery query = new WhereUsedQuery(source);
            query.putValue(WhereUsedQuery.SEARCH_IN_COMMENTS, searchInComments);
            query.putValue(WhereUsedQuery.FIND_REFERENCES, true);
            Prepared prepared = prepare(query, sessionName);
            if (prepared.error() != null) {
                return prepared.error();
            }
            warnings.addAll(prepared.warnings());
            for (RefactoringElement element : prepared.session().getRefactoringElements()) {
                String file = path(element.getParentFile());
                if (file != null && !ProjectPathGuard.isAllowed(file, context)) {
                    outside++;
                } else {
                    usages.add(usage(element, file));
                }
            }
        }
        List<Map<String, Object>> listed = new ArrayList<>(usages);
        Map<String, Object> result = ToolResult.ok("usages",
                listed.size() > MAX_USAGES ? List.copyOf(listed.subList(0, MAX_USAGES)) : listed,
                "usageCount", listed.size());
        if (listed.size() > MAX_USAGES) {
            result.put("truncated", true);
        }
        if (outside > 0) {
            result.put("outsideCount", outside);
        }
        if (!warnings.isEmpty()) {
            result.put("warnings", warnings);
        }
        return result;
    }

    private static Map<String, Object> usage(RefactoringElement element, String file) {
        Map<String, Object> usage = new LinkedHashMap<>();
        if (file != null) {
            usage.put("file", file);
        }
        usage.put("text", element.getText());
        usage.put("displayText", plainText(element.getDisplayText()));
        PositionBounds position = element.getPosition();
        if (position != null) {
            try {
                usage.put("startOffset", position.getBegin().getOffset());
                usage.put("endOffset", position.getEnd().getOffset());
            } catch (RuntimeException ex) {
                LOG.log(Level.FINE, "Could not get position bounds", ex);
            }
        }
        return usage;
    }

    /** A refactoring element's display text without its HTML tags. */
    public static String plainText(String html) {
        return html == null ? "" : html.replaceAll("<[^>]+>", "");
    }

    /** The local path of a file, or its path in its file system; {@code null} for none. */
    public static String path(FileObject file) {
        if (file == null) {
            return null;
        }
        File local = FileUtil.toFile(file);
        return local != null ? local.getAbsolutePath() : file.getPath();
    }

    /**
     * The existing file or folder a client means by a path, {@linkplain
     * ProjectPathGuard#resolve resolved} for it. Whether the client may reach
     * it is the caller's check.
     *
     * @return the file, or {@code null} if it does not exist
     */
    public static FileObject fileObject(String path, McpCallContext context) {
        File file = ProjectPathGuard.resolve(path, context);
        return file == null || !file.exists() ? null : FileUtil.toFileObject(file);
    }

    /**
     * The error for a refactoring that would change files the client may not
     * reach, listed under {@code "outsideFiles"}.
     *
     * @return the error, or {@code null} if every file is allowed
     */
    public static Map<String, Object> outsideFilesError(Collection<String> files, McpCallContext context) {
        List<String> outside = new ArrayList<>();
        for (String file : files) {
            if (!ProjectPathGuard.isAllowed(file, context)) {
                outside.add(file);
            }
        }
        if (outside.isEmpty()) {
            return null;
        }
        Map<String, Object> error = ToolResult.error("Nothing was changed: the refactoring would also change "
                + outside.size() + " file(s) outside "
                + (context.workspace() == null ? "the open projects" : "the open projects in " + context.workspace())
                + ": " + String.join(", ", outside));
        error.put("outsideFiles", outside);
        return error;
    }

    public static boolean hasFatalProblem(Problem problem) {
        for (Problem current = problem; current != null; current = current.getNext()) {
            if (current.isFatal()) {
                return true;
            }
        }
        return false;
    }

    public static String collectProblems(Problem problem) {
        if (problem == null) {
            return null;
        }
        StringBuilder sb = new StringBuilder();
        Problem p = problem;
        while (p != null) {
            if (sb.length() > 0) {
                sb.append("; ");
            }
            if (p.isFatal()) {
                sb.append("[FATAL] ");
            }
            sb.append(p.getMessage());
            p = p.getNext();
        }
        return sb.toString();
    }

    private static List<String> collectAffectedFiles(Collection<RefactoringElement> elements) {
        LinkedHashSet<String> seen = new LinkedHashSet<>();
        for (RefactoringElement elem : elements) {
            String file = path(elem.getParentFile());
            if (file != null) {
                seen.add(file);
            }
        }
        return new ArrayList<>(seen);
    }

    public static List<String> collectWarnings(String... messages) {
        List<String> warnings = new ArrayList<>();
        for (String msg : messages) {
            if (msg != null) {
                warnings.add(msg);
            }
        }
        return warnings;
    }
}
