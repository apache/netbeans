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

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.HexFormat;

/**
 * Copies the stdio proxy next to the sockets, so that an agent reaches both
 * through one folder: a sandbox that exposes the socket folder then runs the
 * proxy too, wherever the IDE is installed. The copy is named after its
 * content, so IDEs of different versions sharing the folder keep their own.
 */
final class McpProxyJar {

    static final String PREFIX = "netbeans-mcp-proxy-"; // NOI18N
    static final String SUFFIX = ".jar"; // NOI18N
    private static final int HASH_CHARS = 16;

    private McpProxyJar() {
    }

    /**
     * Makes sure the folder holds a copy of the proxy.
     *
     * @param source    the proxy jar of the installation
     * @param directory the folder of the sockets
     * @return the copy
     */
    static Path install(Path source, Path directory) throws IOException {
        byte[] content = Files.readAllBytes(source);
        Path target = directory.resolve(PREFIX + hash(content) + SUFFIX);
        if (Files.isRegularFile(target) && Arrays.equals(Files.readAllBytes(target), content)) {
            return target;
        }
        McpSocketServer.createOwnerOnlyDirectory(directory);
        // Written aside and renamed: an agent or another IDE never sees a partial jar.
        Path temporary = Files.createTempFile(directory, PREFIX, ".tmp"); // NOI18N
        try {
            Files.write(temporary, content);
            try {
                Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException ex) {
                Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
        return target;
    }

    private static String hash(byte[] content) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(content); // NOI18N
            return HexFormat.of().formatHex(digest).substring(0, HASH_CHARS);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }
}
