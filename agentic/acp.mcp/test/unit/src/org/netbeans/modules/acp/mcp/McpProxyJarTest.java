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
import java.util.List;
import java.util.stream.Stream;
import org.netbeans.junit.NbTestCase;

public class McpProxyJarTest extends NbTestCase {

    public McpProxyJarTest(String name) {
        super(name);
    }

    public void testCopiesTheProxyNextToTheSockets() throws Exception {
        Path source = Files.write(getWorkDir().toPath().resolve("netbeans-mcp-proxy.jar"), new byte[]{1, 2, 3});
        Path directory = getWorkDir().toPath().resolve("mcp").resolve("ide");

        Path installed = McpProxyJar.install(source, directory);
        assertEquals(directory, installed.getParent());
        assertTrue(installed.getFileName().toString().matches("netbeans-mcp-proxy-[0-9a-f]{16}\\.jar"));
        assertEquals(List.of((byte) 1, (byte) 2, (byte) 3), bytes(installed));

        FileTime written = FileTime.fromMillis(1_000_000L);
        Files.setLastModifiedTime(installed, written);
        assertEquals("an intact copy is kept", installed, McpProxyJar.install(source, directory));
        assertEquals(written, Files.getLastModifiedTime(installed));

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

    private static List<Byte> bytes(Path file) throws Exception {
        byte[] content = Files.readAllBytes(file);
        Byte[] boxed = new Byte[content.length];
        for (int i = 0; i < content.length; i++) {
            boxed[i] = content[i];
        }
        return List.of(boxed);
    }
}
