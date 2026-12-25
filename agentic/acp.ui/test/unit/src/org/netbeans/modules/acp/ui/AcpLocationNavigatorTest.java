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

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;
import junit.framework.TestCase;
import org.openide.filesystems.FileUtil;

public class AcpLocationNavigatorTest extends TestCase {

    private Path workDir;

    @Override
    protected void setUp() throws Exception {
        workDir = Files.createTempDirectory("acp-nav");
    }

    @Override
    protected void tearDown() throws Exception {
        try (Stream<Path> paths = Files.walk(workDir)) {
            paths.sorted(Comparator.reverseOrder()).forEach(path -> path.toFile().delete());
        }
    }

    public void testParsesOptionalOneBasedLine() {
        assertEquals(new AcpLocationNavigator.Location("/work/Some File.java", 12),
                AcpLocationNavigator.parseNavUrl("acp-nav:/work/Some File.java:12"));
        assertEquals(new AcpLocationNavigator.Location("src/C.java", null),
                AcpLocationNavigator.parseNavUrl("acp-nav:src/C.java"));
    }

    public void testPreservesWindowsDriveAndNonLineColons() {
        assertEquals(new AcpLocationNavigator.Location("C:\\src\\C.java", 4),
                AcpLocationNavigator.parseNavUrl("acp-nav:C:\\src\\C.java:4"));
        assertEquals(new AcpLocationNavigator.Location("/work/file:note", null),
                AcpLocationNavigator.parseNavUrl("acp-nav:/work/file:note"));
        assertEquals(new AcpLocationNavigator.Location("file:0", null),
                AcpLocationNavigator.parseNavUrl("acp-nav:file:0"));
    }

    public void testIgnoresOtherAndEmptyLinks() {
        assertNull(AcpLocationNavigator.parseNavUrl(null));
        assertNull(AcpLocationNavigator.parseNavUrl("acp-diff:diff-2"));
        assertNull(AcpLocationNavigator.parseNavUrl("acp-nav:"));
    }

    public void testParsesFileUrls() {
        assertEquals(new AcpLocationNavigator.Location("/work/My File.java", 12),
                AcpLocationNavigator.parseLink("file:///work/My%20File.java#L12"));
        assertEquals(new AcpLocationNavigator.Location("/work/a+b.java", 12),
                AcpLocationNavigator.parseLink("file:///work/a+b.java#L12-L20"));
        assertEquals(new AcpLocationNavigator.Location("/work/C.java", 7),
                AcpLocationNavigator.parseLink("file://localhost/work/C.java:7"));
        assertEquals(new AcpLocationNavigator.Location("C:/src/C.java", 3),
                AcpLocationNavigator.parseLink("FILE:///C:/src/C.java#3"));
        assertEquals(new AcpLocationNavigator.Location("/work/C.java", null),
                AcpLocationNavigator.parseLink("file:/work/C.java#section"));
        assertNull(AcpLocationNavigator.parseLink("file://server/share/C.java"));
    }

    public void testParsesRelativeLinksAndIgnoresOtherSchemes() {
        assertEquals(new AcpLocationNavigator.Location("src/C.java", 5),
                AcpLocationNavigator.parseLink("src/C.java#L5"));
        assertEquals(new AcpLocationNavigator.Location("C:\\src\\C.java", null),
                AcpLocationNavigator.parseLink("C:\\src\\C.java"));
        assertEquals(new AcpLocationNavigator.Location("/abs/C.java", 2),
                AcpLocationNavigator.parseLink("acp-nav:/abs/C.java:2"));
        assertNull(AcpLocationNavigator.parseLink("https://example.org/C.java"));
        assertNull(AcpLocationNavigator.parseLink("mailto:someone@example.org"));
        assertNull(AcpLocationNavigator.parseLink("#heading"));
        assertNull(AcpLocationNavigator.parseLink("//example.org/C.java"));
        assertNull(AcpLocationNavigator.parseLink(""));
        assertNull(AcpLocationNavigator.parseLink(null));
    }

    public void testResolvesAbsoluteAndRelativePaths() throws IOException {
        File file = create("src/org/demo/Foo.java");
        assertEquals(List.of(file), AcpLocationNavigator.resolve(file.getPath(), null));
        assertEquals(List.of(file), AcpLocationNavigator.resolve("src/org/demo/Foo.java", workDir.toFile()));
        assertEquals(List.of(), AcpLocationNavigator.resolve(workDir.resolve("Missing.java").toString(), null));
        assertEquals(List.of(), AcpLocationNavigator.resolve("src", workDir.toFile()));
    }

    public void testFindsBareNamesByTrailingPathElements() throws IOException {
        File foo = create("module/src/org/demo/Foo.java");
        File first = create("a/src/Bundle.properties");
        create("b/src/Bundle.properties");
        create("module/build/generated/org/demo/Foo.java");
        create(".git/org/demo/Foo.java");

        assertEquals(List.of(foo), AcpLocationNavigator.resolve("Foo.java", workDir.toFile()));
        assertEquals(List.of(foo), AcpLocationNavigator.resolve("demo/Foo.java", workDir.toFile()));
        assertEquals(List.of(foo), AcpLocationNavigator.resolve("./org/demo/Foo.java", workDir.toFile()));
        assertEquals(2, AcpLocationNavigator.resolve("Bundle.properties", workDir.toFile()).size());
        assertEquals(List.of(first), AcpLocationNavigator.resolve("a/src/Bundle.properties", workDir.toFile()));
        assertEquals(List.of(), AcpLocationNavigator.resolve("other/Foo.java", workDir.toFile()));
        assertEquals(List.of(), AcpLocationNavigator.resolve("../Foo.java", workDir.toFile()));
    }

    private File create(String relativePath) throws IOException {
        Path path = workDir.resolve(relativePath);
        Files.createDirectories(path.getParent());
        return FileUtil.normalizeFile(Files.createFile(path).toFile());
    }
}
