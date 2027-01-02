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
package org.openide.explorer.view;

import org.junit.Assert;
import org.netbeans.junit.NbTestCase;
import org.openide.nodes.AbstractNode;
import org.openide.nodes.Children;
import org.openide.nodes.Index;
import org.openide.nodes.Node;

/**
 * Tests for {@link DragDropUtilities#calculateReorder}. Expected values are
 * in {@link Index#reorder(int[])} form: {@code perm[i]} is the new position
 * of the node at index {@code i}.
 */
public final class DragDropUtilitiesReorderTest extends NbTestCase {

    public DragDropUtilitiesReorderTest(String name) {
        super(name);
    }

    /** Applies perm the way Index.reorder does and returns the new order. */
    private static String apply(int[] perm, String... names) {
        String[] result = new String[names.length];
        for (int i = 0; i < names.length; i++) {
            result[perm[i]] = names[i];
        }
        return String.join("", result);
    }

    public void testMoveWholeBlockOntoItself() {
        int[] perm = DragDropUtilities.calculateReorder(0, -1, new int[]{2, 1, 0}, 3);
        Assert.assertArrayEquals(new int[]{0, 1, 2}, perm);

        perm = DragDropUtilities.calculateReorder(3, 2, new int[]{2, 1, 0}, 3);
        Assert.assertArrayEquals(new int[]{0, 1, 2}, perm);
    }

    public void testReorderSimple() {
        // [A,B,C]: drag C between A and B
        int[] perm = DragDropUtilities.calculateReorder(1, 0, new int[]{2}, 3);
        Assert.assertArrayEquals(new int[]{0, 2, 1}, perm);
        assertEquals("ACB", apply(perm, "A", "B", "C"));
    }

    public void testReorderIgnoresOutOfRangeAndDuplicateIndexes() {
        int[] perm = DragDropUtilities.calculateReorder(1, 0, new int[]{5, 2, -1, 2}, 3);
        Assert.assertArrayEquals(new int[]{0, 2, 1}, perm);
    }

    public void testReorderMultipleDown() {
        // [A,B,C,D]: drag A,B between C and D
        int[] perm = DragDropUtilities.calculateReorder(3, 2, new int[]{1, 0}, 4);
        Assert.assertArrayEquals(new int[]{1, 2, 0, 3}, perm);
        assertEquals("CABD", apply(perm, "A", "B", "C", "D"));
    }

    public void testReorderMultipleUp() {
        // [A,B,C,D]: drag C,D between A and B
        int[] perm = DragDropUtilities.calculateReorder(1, 0, new int[]{2, 3}, 4);
        Assert.assertArrayEquals(new int[]{0, 3, 1, 2}, perm);
        assertEquals("ACDB", apply(perm, "A", "B", "C", "D"));
    }

    public void testReorderMultipleFromBothSides() {
        // [A,B,C,D,E,F]: drag A,B,E between C and D
        int[] perm = DragDropUtilities.calculateReorder(3, 2, new int[]{1, 0, 4}, 6);
        Assert.assertArrayEquals(new int[]{1, 2, 0, 4, 3, 5}, perm);
        assertEquals("CABEDF", apply(perm, "A", "B", "C", "D", "E", "F"));
    }

    public void testReorderEdges() {
        // [A,B,C]: drag C before A
        int[] perm = DragDropUtilities.calculateReorder(0, -1, new int[]{2}, 3);
        Assert.assertArrayEquals(new int[]{1, 2, 0}, perm);
        assertEquals("CAB", apply(perm, "A", "B", "C"));

        // [A,B,C]: drag A after C
        perm = DragDropUtilities.calculateReorder(3, 2, new int[]{0}, 3);
        Assert.assertArrayEquals(new int[]{2, 0, 1}, perm);
        assertEquals("BCA", apply(perm, "A", "B", "C"));
    }

    public void testInvalidCases() {
        Assert.assertNull(DragDropUtilities.calculateReorder(-1, 2, new int[]{0}, 3));
        Assert.assertNull(DragDropUtilities.calculateReorder(2, 3, new int[]{0}, 3));
        Assert.assertNull(DragDropUtilities.calculateReorder(1, 1, new int[]{0}, 3));
        Assert.assertNull(DragDropUtilities.calculateReorder(0, -2, new int[]{0}, 3));
        Assert.assertNull(DragDropUtilities.calculateReorder(4, 3, new int[]{0}, 3));
        Assert.assertNull(DragDropUtilities.calculateReorder(2, 0, new int[]{0}, 3));
        Assert.assertNull(DragDropUtilities.calculateReorder(1, 0, new int[]{3, 4, 5}, 3));
    }

    public void testPermutationWorksWithIndexReorder() {
        Index.ArrayChildren children = new Index.ArrayChildren();
        Node[] nodes = new Node[4];
        for (int i = 0; i < nodes.length; i++) {
            nodes[i] = new AbstractNode(Children.LEAF);
            nodes[i].setName(String.valueOf((char) ('A' + i)));
        }
        children.add(nodes);

        // drag C,D between A and B
        int[] perm = DragDropUtilities.calculateReorder(1, 0, new int[]{2, 3}, children.getNodesCount());
        children.reorder(perm);

        StringBuilder order = new StringBuilder();
        for (Node n : children.getNodes()) {
            order.append(n.getName());
        }
        assertEquals("ACDB", order.toString());
    }
}
