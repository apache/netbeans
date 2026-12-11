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
package org.netbeans.modules.acp.ui;

import java.util.List;
import junit.framework.TestCase;

public class AcpFileReferencesTest extends TestCase {

    public void testFindsPathsWithLines() {
        String text = "(Medium) /home/me/src/AcpConnection.java:1345-1355 retains modes; see Foo.java:12:5 and pom.xml.";
        List<AcpFileReferences.Reference> refs = AcpFileReferences.find(text);
        assertEquals(3, refs.size());
        assertReference(text, refs.get(0), "/home/me/src/AcpConnection.java:1345-1355", "/home/me/src/AcpConnection.java", 1345);
        assertReference(text, refs.get(1), "Foo.java:12:5", "Foo.java", 12);
        assertReference(text, refs.get(2), "pom.xml", "pom.xml", null);
        assertEquals("acp-nav:/home/me/src/AcpConnection.java:1345", refs.get(0).navUrl());
        assertEquals("acp-nav:pom.xml", refs.get(2).navUrl());
    }

    public void testFindsRelativeWindowsAndHomePaths() {
        assertPaths("./src/a_b/C.java:3", "./src/a_b/C.java");
        assertPaths("C:\\work\\src\\C.java:4", "C:\\work\\src\\C.java");
        assertPaths("~/notes/todo.weird", "~/notes/todo.weird");
        assertPaths("agentic/acp.ui/nbproject/project.properties", "agentic/acp.ui/nbproject/project.properties");
        assertPaths("module-info.java,Bundle.properties", "module-info.java", "Bundle.properties");
    }

    public void testIgnoresNamesThatAreNotFiles() {
        assertPaths("java.util.List and org.netbeans.Foo#bar");
        assertPaths("e.g. node, 10 a.m., v1.2.3, example.com:8080, www.example.org");
        assertPaths("https://example.org/docs/index.html and http://host:80/a/b.java");
        assertPaths("call foo.bar() then Foo.javaBean");
    }

    public void testZeroLineMeansNoLine() {
        List<AcpFileReferences.Reference> refs = AcpFileReferences.find("Foo.java:0");
        assertEquals(1, refs.size());
        assertNull(refs.get(0).line());
    }

    private static void assertReference(String text, AcpFileReferences.Reference ref, String matched,
            String path, Integer line) {
        assertEquals(matched, text.substring(ref.start(), ref.end()));
        assertEquals(path, ref.path());
        assertEquals(line, ref.line());
    }

    private static void assertPaths(String text, String... expected) {
        assertEquals(text, List.of(expected),
                AcpFileReferences.find(text).stream().map(AcpFileReferences.Reference::path).toList());
    }
}
