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
package org.netbeans.modules.acp.mcp;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.stream.Stream;
import org.netbeans.junit.NbTestCase;

public class McpProxyJarTest extends NbTestCase {

    public McpProxyJarTest(String name) {
        super(name);
    }

    public void testCopiesTheProxyNextToTheSockets() throws Exception {
        clearWorkDir();
        Path source = Files.write(getWorkDir().toPath().resolve("netbeans-mcp-proxy.jar"), new byte[]{1, 2, 3});
        Path directory = getWorkDir().toPath().resolve("mcp").resolve("ide");

        Path installed = McpProxyJar.install(source, directory);
        assertEquals(directory, installed.getParent());
        assertTrue(installed.getFileName().toString().matches("netbeans-mcp-proxy-[0-9a-f]{16}\\.jar"));
        assertEquals(List.of((byte) 1, (byte) 2, (byte) 3), bytes(installed));

        FileTime written = FileTime.fromMillis(1_000_000L);
        Files.setLastModifiedTime(installed, written);
        Path inode = Files.createLink(getWorkDir().toPath().resolve("same-file"), installed);
        assertEquals("an intact copy is kept", installed, McpProxyJar.install(source, directory));
        assertTrue("and not written again", Files.isSameFile(inode, installed));
        assertTrue("but marked as used", Files.getLastModifiedTime(installed).compareTo(written) > 0);

        Files.write(installed, new byte[]{1, 2});
        assertEquals(installed, McpProxyJar.install(source, directory));
        assertEquals("a damaged copy is replaced", List.of((byte) 1, (byte) 2, (byte) 3), bytes(installed));

        Files.write(source, new byte[]{4});
        Path other = McpProxyJar.install(source, directory);
        assertFalse("another proxy gets its own copy", other.equals(installed));
        assertTrue("the first copy stays for the IDE that uses it", Files.isRegularFile(installed));
        try (Stream<Path> files = Files.list(directory)) {
            assertEquals("no temporary file is left", 2, files.count());
        }
    }

    /** Copies no IDE started with for long are removed; others, and other files, stay. */
    public void testRemovesUnusedCopies() throws Exception {
        clearWorkDir();
        Path source = Files.write(getWorkDir().toPath().resolve("netbeans-mcp-proxy.jar"), new byte[]{5});
        Path directory = getWorkDir().toPath().resolve("unused");
        Files.createDirectories(directory);
        FileTime old = FileTime.from(Instant.now().minus(McpProxyJar.UNUSED_DAYS + 1, ChronoUnit.DAYS));
        FileTime recent = FileTime.from(Instant.now().minus(McpProxyJar.UNUSED_DAYS - 1, ChronoUnit.DAYS));
        Path oldCopy = Files.write(directory.resolve(McpProxyJar.PREFIX + "0000000000000000.jar"), new byte[]{0});
        Path oldTemporary = Files.write(directory.resolve(McpProxyJar.PREFIX + "123.tmp"), new byte[]{0});
        Path recentCopy = Files.write(directory.resolve(McpProxyJar.PREFIX + "1111111111111111.jar"), new byte[]{1});
        Path socket = Files.write(directory.resolve("42.sock"), new byte[0]);
        Path oldOther = Files.write(directory.resolve(McpProxyJar.PREFIX + "notes.txt"), new byte[0]);
        for (Path file : List.of(oldCopy, oldTemporary, socket, oldOther)) {
            Files.setLastModifiedTime(file, old);
        }
        Files.setLastModifiedTime(recentCopy, recent);

        Path installed = McpProxyJar.install(source, directory);
        Files.setLastModifiedTime(installed, old);
        McpProxyJar.install(source, directory);
        assertTrue(Files.isRegularFile(installed));
        assertFalse(Files.exists(oldCopy));
        assertFalse(Files.exists(oldTemporary));
        assertTrue(Files.exists(recentCopy));
        assertTrue(Files.exists(socket));
        assertTrue(Files.exists(oldOther));
    }

    private static List<Byte> bytes(Path file) throws Exception {
        byte[] content = Files.readAllBytes(file);
        Byte[] boxed = new Byte[content.length];
        for (int i = 0; i < content.length; i++) {
            boxed[i] = content[i];
        }
        return List.of(boxed);
    }
}
