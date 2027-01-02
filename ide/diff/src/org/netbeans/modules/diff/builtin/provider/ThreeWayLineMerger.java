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

package org.netbeans.modules.diff.builtin.provider;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.netbeans.api.diff.Difference;
import org.openide.text.ExternalChangeResolver;

/**
 * A simple three-way line merge.
 *
 * <p>Computes the changes of the "ours" and the "theirs" content against the
 * common "base" content using the built-in line diff and applies them both
 * when they do not conflict. Two changes conflict when they treat the same
 * base line differently (replace it with different content, or one side
 * changes a line the other side deletes). Identical changes, insertions at
 * the same position and non-overlapping changes merge cleanly.
 *
 * <p>Lines are separated by {@code "\n"} (the NetBeans document convention)
 * and a line keeps its trailing separator, so CRLF content
 * (a {@code "\r"} at the end of the line) round-trips unchanged.
 */
@SuppressWarnings("AccessingNonPublicFieldOfAnotherObject")
public final class ThreeWayLineMerger {

    private ThreeWayLineMerger() {}

    /**
     * Merges the changes of the {@code ours} and the {@code theirs} content
     * made against the common {@code base} content.
     *
     * @param base the content both changes were made against
     * @param ours the current content of the modified document
     * @param theirs the current content of the externally changed file
     * @return the merged content or {@code null} when the changes conflict
     */
    public static String merge(String base, String ours, String theirs) {
        if (base == null || ours == null || theirs == null) {
            return null;
        }
        if (base.equals(ours)) {
            return theirs;
        }
        if (base.equals(theirs)) {
            return ours;
        }
        if (ours.equals(theirs)) {
            return theirs;
        }
        String[] baseLines = splitLines(base);
        String[] ourLines = splitLines(ours);
        String[] theirLines = splitLines(theirs);
        Op[] ourOps = toOps(ourLines, diff(baseLines, ourLines));
        Op[] theirOps = toOps(theirLines, diff(baseLines, theirLines));
        if (hasConflict(ourOps, theirOps)) {
            return null;
        }
        return build(baseLines, ourOps, theirOps);
    }

    private static Difference[] diff(String[] lines1, String[] lines2) {
        return HuntDiff.diff(lines1, lines2, new BuiltInDiffProvider.Options());
    }

    /**
     * Computes the edits transforming {@code from} into {@code to}:
     * character offsets into {@code from}, ascending, non-overlapping.
     * The diff is line-based, so edit ranges are line-aligned.
     */
    public static List<ExternalChangeResolver.Edit> editsTo(String from, String to) {
        String[] fromLines = splitLines(from);
        String[] toLines = splitLines(to);
        int[] lineStart = new int[fromLines.length + 1];
        for (int i = 0; i < fromLines.length; i++) {
            lineStart[i + 1] = lineStart[i] + fromLines[i].length();
        }
        Difference[] diffs = diff(fromLines, toLines);
        List<ExternalChangeResolver.Edit> edits = new ArrayList<>(diffs.length);
        for (Difference d : diffs) {
            switch (d.getType()) {
                case Difference.ADD ->
                    // firstStart is the 0-based insertion point into fromLines
                    edits.add(new ExternalChangeResolver.Edit(
                        lineStart[d.getFirstStart()], 0,
                        concat(toLines, d.getSecondStart(), d.getSecondEnd())));
                case Difference.DELETE ->
                    edits.add(new ExternalChangeResolver.Edit(
                        lineStart[d.getFirstStart() - 1],
                        lineStart[d.getFirstEnd()] - lineStart[d.getFirstStart() - 1], ""));
                default ->
                    edits.add(new ExternalChangeResolver.Edit(
                        lineStart[d.getFirstStart() - 1],
                        lineStart[d.getFirstEnd()] - lineStart[d.getFirstStart() - 1],
                        concat(toLines, d.getSecondStart(), d.getSecondEnd())));
            }
        }
        return edits;
    }

    private static String concat(String[] lines, int start, int end) {
        StringBuilder sb = new StringBuilder();
        for (int i = start; i <= end; i++) {
            sb.append(lines[i - 1]);
        }
        return sb.toString();
    }

    /**
     * A single change of one side against the base content: either an
     * insertion at a position ({@code isAdd}, {@code pos} is the 0-based
     * insertion point) or a replacement of the base lines
     * {@code pos}..{@code end} (0-based, inclusive) with {@code lines}
     * (empty for a pure deletion).
     */
    private record Op(boolean isAdd, int pos, int end, String[] lines) {}

    private static Op[] toOps(String[] srcLines, Difference[] diffs) {
        Op[] ops = new Op[diffs.length];
        for (int i = 0; i < diffs.length; i++) {
            Difference d = diffs[i];
            ops[i] = switch (d.getType()) {
                case Difference.ADD -> new Op(true, d.getFirstStart(), -1, range(srcLines, d.getSecondStart(), d.getSecondEnd()));
                case Difference.DELETE -> new Op(false, d.getFirstStart() - 1, d.getFirstEnd() - 1, new String[0]);
                default -> new Op(false, d.getFirstStart() - 1, d.getFirstEnd() - 1, range(srcLines, d.getSecondStart(), d.getSecondEnd()));
            };
        }
        return ops;
    }

    private static String[] range(String[] lines, int start, int end) {
        String[] out = new String[end - start + 1];
        System.arraycopy(lines, start - 1, out, 0, out.length);
        return out;
    }

    /**
     * Checks whether any change of the first side conflicts with a change of
     * the second side.
     */
    private static boolean hasConflict(Op[] o1, Op[] o2) {
        for (Op a : o1) {
            for (Op b : o2) {
                if (a.isAdd && b.isAdd) {
                    continue; // insertions never conflict, ours is emitted first
                }
                if (a.isAdd || b.isAdd) {
                    Op add = a.isAdd ? a : b;
                    Op rep = a.isAdd ? b : a;
                    // conflict when the insertion point is strictly inside
                    // the base lines replaced by the other side
                    if (rep.pos < add.pos && add.pos <= rep.end) {
                        return true;
                    }
                } else if (a.pos <= b.end && b.pos <= a.end
                        && !compatibleReplacements(a, b)) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Whether two overlapping replacements treat the shared base lines the
     * same way: both are deletions or both are one-to-one replacements with
     * identical replacement lines on the shared range.
     */
    private static boolean compatibleReplacements(Op a, Op b) {
        if (a.lines.length == 0 && b.lines.length == 0) {
            return true;
        }
        if (a.lines.length != a.end - a.pos + 1 || b.lines.length != b.end - b.pos + 1) {
            return false;
        }
        int lo = Math.max(a.pos, b.pos);
        int hi = Math.min(a.end, b.end);
        for (int i = lo; i <= hi; i++) {
            if (!a.lines[i - a.pos].equals(b.lines[i - b.pos])) {
                return false;
            }
        }
        return true;
    }

    /**
     * Walks the base lines and emits for each position the insertions at the
     * position and the replacement lines of the change touching the line,
     * the unchanged base line otherwise.
     */
    private static String build(String[] baseLines, Op[] o1, Op[] o2) {
        int n = baseLines.length;
        List<List<String>> replaced = new ArrayList<>(Collections.nCopies(n, null));
        List<List<String>> inserted = new ArrayList<>(n + 1);
        for (int i = 0; i <= n; i++) {
            inserted.add(new ArrayList<>(2));
        }
        fill(o1, replaced, inserted);
        fill(o2, replaced, inserted);
        StringBuilder sb = new StringBuilder(baseLines.length * 8 + opLinesLen(o1) + opLinesLen(o2));
        for (int i = 0; i <= n; i++) {
            for (String line : inserted.get(i)) {
                sb.append(line);
            }
            if (i < n) {
                List<String> lines = replaced.get(i);
                if (lines == null) {
                    sb.append(baseLines[i]);
                } else {
                    for (String line : lines) {
                        sb.append(line);
                    }
                }
            }
        }
        return sb.toString();
    }

    private static int opLinesLen(Op[] ops) {
        int len = 0;
        for (Op op : ops) {
            for (String line : op.lines) {
                len += line.length();
            }
        }
        return len;
    }

    private static void fill(Op[] ops, List<List<String>> replaced, List<List<String>> inserted) {
        for (Op op : ops) {
            if (op.isAdd) {
                inserted.get(op.pos).addAll(Arrays.asList(op.lines));
            } else if (op.lines.length == op.end - op.pos + 1) {
                // one-to-one: each base line has its own replacement
                for (int i = op.pos; i <= op.end; i++) {
                    if (replaced.get(i) == null) {
                        replaced.set(i, List.of(op.lines[i - op.pos]));
                    }
                }
            } else {
                // whole block: emit all lines at the first position, delete the rest
                replaced.set(op.pos, List.of(op.lines));
                for (int i = op.pos + 1; i <= op.end; i++) {
                    replaced.set(i, List.of());
                }
            }
        }
    }

    /**
     * Splits the content into lines on {@code "\n"}, each line keeps its
     * trailing separator (and a {@code "\r"} before it, so CRLF content
     * round-trips unchanged). An empty content has no lines.
     */
    private static String[] splitLines(String s) {
        List<String> lines = new ArrayList<>();
        int start = 0;
        for (int i = 0; i < s.length(); i++) {
            if (s.charAt(i) == '\n') {
                lines.add(s.substring(start, i + 1));
                start = i + 1;
            }
        }
        if (start < s.length()) {
            lines.add(s.substring(start));
        }
        return lines.toArray(String[]::new);
    }
}
