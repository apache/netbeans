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
package org.netbeans.modules.acp.api;

import java.io.IOException;
import java.io.Reader;
import java.io.StringWriter;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.channels.Channels;
import java.nio.channels.SeekableByteChannel;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AccessDeniedException;
import java.nio.file.DirectoryStream;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.OpenOption;
import java.nio.file.Path;
import java.nio.file.SecureDirectoryStream;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributeView;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Iterator;
import java.util.List;
import java.util.Set;

final class AcpWorkspaceFiles {

    private AcpWorkspaceFiles() {
    }

    static Path resolve(List<Path> roots, Path requested, boolean allowNewFile) throws IOException {
        if (!requested.isAbsolute() || requested.getParent() == null) {
            throw new AccessDeniedException(requested.toString(), null, "An absolute file path is required");
        }
        Path resolved;
        try {
            resolved = requested.toRealPath();
        } catch (NoSuchFileException ex) {
            if (!allowNewFile || requested.getFileName().toString().equals("..")
                    || requested.getFileName().toString().equals(".")) {
                throw ex;
            }
            resolved = createParents(roots, requested.getParent()).resolve(requested.getFileName());
        }
        for (Path root : roots) {
            if (resolved.startsWith(root) && !resolved.equals(root)) {
                return resolved;
            }
        }
        throw new AccessDeniedException(requested.toString(), null, "Path is outside the session directories");
    }

    private static Path createParents(List<Path> roots, Path parent) throws IOException {
        Deque<Path> missing = new ArrayDeque<>();
        Path ancestor = parent;
        Path real;
        while (true) {
            try {
                real = ancestor.toRealPath();
                break;
            } catch (NoSuchFileException ex) {
                Path name = ancestor.getFileName();
                if (name == null || name.toString().equals(".") || name.toString().equals("..")) {
                    throw new AccessDeniedException(parent.toString(), null, "Invalid missing directory");
                }
                missing.push(name);
                ancestor = ancestor.getParent();
                if (ancestor == null) {
                    throw ex;
                }
            }
        }
        if (!Files.isDirectory(real) || roots.stream().noneMatch(real::startsWith)) {
            throw new AccessDeniedException(parent.toString(), null, "Parent is outside the session directories");
        }
        while (!missing.isEmpty()) {
            Path next = real.resolve(missing.pop());
            // Java has no handle-relative mkdir. A concurrent replacement of an
            // ancestor can redirect creation between these checks and mkdir.
            checkPortableParent(next);
            try {
                Files.createDirectory(next);
            } catch (FileAlreadyExistsException ex) {
                // A concurrent creator is acceptable only if it made a directory.
            }
            if (!Files.readAttributes(next, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS).isDirectory()) {
                throw new AccessDeniedException(next.toString(), null, "A directory without symbolic links is required");
            }
            Path actual = next.toRealPath();
            if (!actual.equals(next) || roots.stream().noneMatch(actual::startsWith)) {
                throw new AccessDeniedException(next.toString(), null, "Parent is outside the session directories");
            }
            real = actual;
        }
        return real;
    }

    static String read(Path resolved, int start, Integer limit) throws IOException {
        return withParent(resolved, (directory, name) -> {
            requireRegularFile(directory, name);
            return read(directory, name, start, limit);
        }, () -> readPortable(resolved, start, limit));
    }

    private static String read(SecureDirectoryStream<Path> directory, Path name, int start,
            Integer limit) throws IOException {
        try (SeekableByteChannel channel = directory.newByteChannel(name,
                Set.of(StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS))) {
            return read(channel, start, limit);
        }
    }

    private static String read(SeekableByteChannel channel, int start, Integer limit) throws IOException {
        try (Reader reader = Channels.newReader(channel, StandardCharsets.UTF_8)) {
            return read(reader, start, limit);
        }
    }

    /** Returns {@code limit} lines (all when {@code null}) starting at the 1-based line {@code start}. */
    static String read(Reader reader, int start, Integer limit) throws IOException {
        if (start == 1 && limit == null) {
            StringWriter content = new StringWriter();
            reader.transferTo(content);
            return content.toString();
        }
        StringBuilder content = new StringBuilder();
        int line = 1;
        int ch;
        while ((ch = reader.read()) != -1) {
            if (line >= start) {
                content.append((char) ch);
            }
            if (ch == '\n') {
                line++;
                if (limit != null && (long) line - start >= limit) {
                    break;
                }
            }
        }
        return content.toString();
    }

    static String write(Path resolved, String content) throws IOException {
        ByteBuffer bytes = StandardCharsets.UTF_8.newEncoder().encode(CharBuffer.wrap(content));
        return withParent(resolved, (directory, name) -> {
            boolean exists;
            try {
                requireRegularFile(directory, name);
                exists = true;
            } catch (NoSuchFileException ex) {
                exists = false;
            }
            String previous = null;
            if (exists) {
                try {
                    previous = read(directory, name, 1, null);
                } catch (AccessDeniedException | CharacterCodingException ex) {
                    // A write-only or non-UTF-8 file has no text to show in the preview.
                }
            }
            Set<OpenOption> options = exists
                    ? Set.of(StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING, LinkOption.NOFOLLOW_LINKS)
                    : Set.of(StandardOpenOption.WRITE, StandardOpenOption.CREATE_NEW, LinkOption.NOFOLLOW_LINKS);
            try (SeekableByteChannel channel = directory.newByteChannel(name, options)) {
                while (bytes.hasRemaining()) {
                    channel.write(bytes);
                }
            }
            return previous;
        }, () -> writePortable(resolved, content));
    }

    // This fallback checks each component and refuses links, but cannot make the
    // checks and the open atomic. A concurrent rename can still redirect access.
    static String readPortable(Path file, int start, Integer limit) throws IOException {
        checkPortableParent(file);
        requireRegularFile(file);
        try (SeekableByteChannel channel = Files.newByteChannel(file,
                Set.of(StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS))) {
            return read(channel, start, limit);
        }
    }

    static String writePortable(Path file, String content) throws IOException {
        ByteBuffer bytes = StandardCharsets.UTF_8.newEncoder().encode(CharBuffer.wrap(content));
        checkPortableParent(file);
        boolean exists;
        try {
            requireRegularFile(file);
            exists = true;
        } catch (NoSuchFileException ex) {
            exists = false;
        }
        String previous = null;
        if (exists) {
            try {
                previous = readPortable(file, 1, null);
            } catch (AccessDeniedException | CharacterCodingException ex) {
                // A write-only or non-UTF-8 file has no text to show in the preview.
            }
        }
        Set<OpenOption> options = exists
                ? Set.of(StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING, LinkOption.NOFOLLOW_LINKS)
                : Set.of(StandardOpenOption.WRITE, StandardOpenOption.CREATE_NEW, LinkOption.NOFOLLOW_LINKS);
        try (SeekableByteChannel channel = Files.newByteChannel(file, options)) {
            while (bytes.hasRemaining()) {
                channel.write(bytes);
            }
        }
        return previous;
    }

    private static void checkPortableParent(Path file) throws IOException {
        Path current = file.getRoot();
        for (Path component : file.getParent()) {
            current = current.resolve(component);
            if (!Files.readAttributes(current, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS).isDirectory()) {
                throw new AccessDeniedException(current.toString(), null, "A directory without symbolic links is required");
            }
        }
    }

    private static void requireRegularFile(Path file) throws IOException {
        if (!Files.readAttributes(file, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS).isRegularFile()) {
            throw new AccessDeniedException(file.toString(), null, "A regular file is required");
        }
    }

    private static void requireRegularFile(SecureDirectoryStream<Path> directory, Path name) throws IOException {
        BasicFileAttributes attributes = directory.getFileAttributeView(name,
                BasicFileAttributeView.class, LinkOption.NOFOLLOW_LINKS).readAttributes();
        if (!attributes.isRegularFile()) {
            throw new AccessDeniedException(name.toString(), null, "A regular file is required");
        }
    }

    private static <T> T withParent(Path file, FileAction<T> action, PortableAction<T> fallback) throws IOException {
        // Walk from the filesystem root with directory handles so no component can be
        // redirected through a symbolic link after the path has been authorized.
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(file.getRoot())) {
            if (!(stream instanceof SecureDirectoryStream<Path> directory)) {
                return fallback.run();
            }
            return withParent(directory, file.iterator(), action);
        }
    }

    private static <T> T withParent(SecureDirectoryStream<Path> directory,
            Iterator<Path> components, FileAction<T> action) throws IOException {
        Path name = components.next();
        if (!components.hasNext()) {
            return action.run(directory, name);
        }
        try (SecureDirectoryStream<Path> child = directory.newDirectoryStream(name, LinkOption.NOFOLLOW_LINKS)) {
            return withParent(child, components, action);
        }
    }

    @FunctionalInterface
    private interface FileAction<T> {

        T run(SecureDirectoryStream<Path> directory, Path name) throws IOException;
    }

    @FunctionalInterface
    private interface PortableAction<T> {
        T run() throws IOException;
    }
}
