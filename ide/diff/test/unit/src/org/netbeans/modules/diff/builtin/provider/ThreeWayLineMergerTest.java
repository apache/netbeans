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

import java.util.List;
import org.netbeans.junit.NbTestCase;
import org.openide.text.ExternalChangeResolver;

/**
 * Test of the three-way line merge.
 */
public class ThreeWayLineMergerTest extends NbTestCase {

    public ThreeWayLineMergerTest(String name) {
        super(name);
    }

    private void assertMerge(String base, String ours, String theirs, String expected) {
        assertEquals(expected, ThreeWayLineMerger.merge(base, ours, theirs));
    }

    private void assertConflict(String base, String ours, String theirs) {
        assertNull(ThreeWayLineMerger.merge(base, ours, theirs));
    }

    public void testNoExternalChange() {
        assertMerge("a\nb\nc\n", "a\nB\nc\n", "a\nb\nc\n", "a\nB\nc\n");
    }

    public void testNoLocalChange() {
        assertMerge("a\nb\nc\n", "a\nb\nc\n", "a\nb2\nc\n", "a\nb2\nc\n");
    }

    public void testIdenticalChange() {
        assertMerge("a\nb\nc\n", "a\nB\nc\n", "a\nB\nc\n", "a\nB\nc\n");
    }

    public void testIdenticalChangeAmongOthers() {
        assertMerge("1\n2\n3\n", "1\n2X\n3\n", "1\n2X\n3Y\n", "1\n2X\n3Y\n");
    }

    public void testDisjointChanges() {
        assertMerge("1\n2\n3\n4\n5\n", "1\n2X\n3\n4\n5\n", "1\n2\n3\n4X\n5\n", "1\n2X\n3\n4X\n5\n");
    }

    public void testConflictingChange() {
        assertConflict("1\n2\n3\n", "1\n2X\n3\n", "1\n2Y\n3\n");
    }

    public void testBothDeleteSameLine() {
        assertMerge("1\n2\n3\n4\n", "1\n3\n4\n", "1\n3\n4X\n", "1\n3\n4X\n");
    }

    public void testDeleteVsChangeConflict() {
        assertConflict("1\n2\n3\n", "1\n3\n", "1\n2X\n3\n");
    }

    public void testAddBothSamePosition() {
        assertMerge("1\n3\n", "1\n2a\n3\n", "1\n2b\n3\n", "1\n2a\n2b\n3\n");
    }

    public void testAddDisjoint() {
        assertMerge("1\n2\n3\n", "1\na\n2\n3\n", "1\n2\nb\n3\n", "1\na\n2\nb\n3\n");
    }

    public void testAddInsideChangedRangeConflict() {
        // insertion point between two lines changed by the other side
        assertConflict("1\n2\n3\n4\n", "1\nX\n4\n", "1\n2\ni\n3\n4\n");
    }

    public void testAddAfterChangedRange() {
        // insertion point just after the changed range, unambiguous
        assertMerge("1\n2\n3\n4\n", "1\nX\n4\n", "1\n2\n3\ni\n4\n", "1\nX\ni\n4\n");
    }

    public void testAddBeforeChangedLine() {
        assertMerge("1\n2\n3\n", "1\n2X\n3\n", "1\na\n2\n3\n", "1\na\n2X\n3\n");
    }

    public void testDeleteRangeVsAddBeforeRange() {
        assertMerge("1\n2\n3\n4\n", "1\n4\n", "1\nX\n2\n3\n4\n", "1\nX\n4\n");
    }

    public void testAddAtEnd() {
        assertMerge("1\n2\n", "1\n2\nX\n", "1\n2\nY\n", "1\n2\nX\nY\n");
    }

    public void testEmptyBase() {
        assertMerge("", "a\n", "b\n", "a\nb\n");
    }

    public void testMultipleChanges() {
        assertMerge(
            "1\n2\n3\n4\n5\n6\n",
            "1X\n2\n3\n4\nZ\n5\n6\n",
            "1\n2\n4\n5\n6X\n",
            "1X\n2\n4\nZ\n5\n6X\n");
    }

    public void testTrailingNewline() {
        assertMerge("a\n", "a\nb\n", "a\nc\n", "a\nb\nc\n");
    }

    public void testEditsToNoChange() {
        assertTrue(ThreeWayLineMerger.editsTo("a\n", "a\n").isEmpty());
    }

    public void testEditsToInsertAtEnd() {
        assertEquals(
            List.of(new ExternalChangeResolver.Edit(4, 0, "c\n")),
            ThreeWayLineMerger.editsTo("a\nb\n", "a\nb\nc\n"));
    }

    public void testEditsToChangeMiddle() {
        assertEquals(
            List.of(new ExternalChangeResolver.Edit(2, 2, "B\n")),
            ThreeWayLineMerger.editsTo("a\nb\nc\n", "a\nB\nc\n"));
    }

    public void testEditsToDeleteLine() {
        assertEquals(
            List.of(new ExternalChangeResolver.Edit(2, 2, "")),
            ThreeWayLineMerger.editsTo("a\nb\nc\n", "a\nc\n"));
    }

    public void testEditsToMultiple() {
        assertEquals(
            List.of(
                new ExternalChangeResolver.Edit(0, 2, "1X\n"),
                new ExternalChangeResolver.Edit(6, 2, "4X\n")),
            ThreeWayLineMerger.editsTo("1\n2\n3\n4\n", "1X\n2\n3\n4X\n"));
    }
}
