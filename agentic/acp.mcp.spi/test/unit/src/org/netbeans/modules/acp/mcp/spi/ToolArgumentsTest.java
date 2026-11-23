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

import java.util.Map;
import org.netbeans.junit.NbTestCase;

public class ToolArgumentsTest extends NbTestCase {

    public ToolArgumentsTest(String name) {
        super(name);
    }

    public void testStrings() {
        assertEquals("a", ToolArguments.string(Map.of("p", "a"), "p"));
        assertNull(ToolArguments.string(Map.of(), "p"));
        assertNull(ToolArguments.string(Map.of("p", " "), "p"));
        assertEquals("a", ToolArguments.requireString(Map.of("p", "a"), "p"));
        assertInvalid(() -> ToolArguments.string(Map.of("p", 1), "p"), "p must be a string");
        assertInvalid(() -> ToolArguments.requireString(Map.of(), "p"), "p is required");
        assertInvalid(() -> ToolArguments.requireString(Map.of("p", ""), "p"), "p is required");
    }

    public void testFlags() {
        assertTrue(ToolArguments.flag(Map.of("f", true), "f"));
        assertFalse(ToolArguments.flag(Map.of(), "f"));
        assertInvalid(() -> ToolArguments.flag(Map.of("f", "true"), "f"), "f must be a boolean");
    }

    public void testIntegers() {
        assertEquals(20, ToolArguments.integer(Map.of(), "n", 20, 1, 100));
        assertEquals(5, ToolArguments.integer(Map.of("n", 5), "n", 20, 1, 100));
        assertEquals(5, ToolArguments.integer(Map.of("n", 5.0), "n", 20, 1, 100));
        assertEquals(100, ToolArguments.integer(Map.of("n", 1_000_000_000_000L), "n", 20, 1, 100));
        assertEquals(1, ToolArguments.integer(Map.of("n", -3), "n", 20, 1, 100));
        assertInvalid(() -> ToolArguments.integer(Map.of("n", 1.5), "n", 20, 1, 100), "n must be an integer");
        assertInvalid(() -> ToolArguments.integer(Map.of("n", "5"), "n", 20, 1, 100), "n must be an integer");
        assertInvalid(() -> ToolArguments.integer(Map.of("n", Double.NaN), "n", 20, 1, 100), "n must be an integer");
    }

    private static void assertInvalid(Runnable read, String message) {
        try {
            read.run();
            fail("Expected: " + message);
        } catch (IllegalArgumentException expected) {
            assertEquals(message, expected.getMessage());
        }
    }

    /** A count is brought into range; a position out of range is an error. */
    public void testCountsAndPositions() {
        assertEquals(1000, ToolArguments.integer(Map.of("n", 5000), "n", 20, 1, 1000));
        assertEquals(1, ToolArguments.integer(Map.of("n", -5), "n", 20, 1, 1000));
        assertEquals(20, ToolArguments.integer(Map.of(), "n", 20, 1, 1000));
        assertEquals(7, ToolArguments.requireInteger(Map.of("line", 7.0), "line", 1));
        for (Object bad : java.util.List.of(0, -1, 2.5, "3", (long) Integer.MAX_VALUE + 1, Double.NaN)) {
            try {
                ToolArguments.requireInteger(Map.of("line", bad), "line", 1);
                fail(String.valueOf(bad));
            } catch (IllegalArgumentException expected) {
                assertTrue(expected.getMessage(), expected.getMessage().startsWith("line must be an integer"));
            }
        }
        try {
            ToolArguments.requireInteger(Map.of(), "line", 1);
            fail("required");
        } catch (IllegalArgumentException expected) {
            assertEquals("line is required", expected.getMessage());
        }
    }
}
