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

import java.io.BufferedReader;
import java.io.IOException;
import java.io.Reader;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.channels.Channels;
import java.nio.channels.SeekableByteChannel;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AccessDeniedException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.DirectoryStream;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.OpenOption;
import java.nio.file.Path;
import java.nio.file.SecureDirectoryStream;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributeView;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.PosixFileAttributeView;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import java.util.UUID;

final class AcpWorkspaceFiles {

    /**
     * The most text read at once, in characters: a whole file, a range of its
     * lines, or the previous text of a file written. Larger text would fill
     * the IDE's memory and the agent's context alike.
     */
    static final int MAX_TEXT_CHARS = 16 * 1024 * 1024;
    private static final String TEMPORARY_SUFFIX = ".acp.tmp"; // NOI18N

    private AcpWorkspaceFiles() {
    }

    /** Text longer than {@link #MAX_TEXT_CHARS}. */
    static final class TextTooLargeException extends IOException {
        private static final long serialVersionUID = 1L;

        TextTooLargeException() {
            super("The text is longer than " + MAX_TEXT_CHARS + " characters: read fewer lines at once");
        }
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

    /**
     * Resolves a file an agent writes: as {@link #resolve} for a new file,
     * but never in a Git directory, where a hook or configuration would run
     * commands. The path is checked as given, before any missing folder is
     * created, and as resolved, through any link.
     */
    static Path resolveForWrite(List<Path> roots, Path requested) throws IOException {
        if (requested.isAbsolute()) {
            requireOutsideGitDirectory(requested.normalize());
        }
        Path resolved = resolve(roots, requested, true);
        requireOutsideGitDirectory(resolved);
        return resolved;
    }

    /**
     * Refuses a path in a Git directory: one named {@code .git}, in any case,
     * whether a folder or the file that points to one, or any folder holding
     * a repository's {@code HEAD}, {@code objects} and {@code refs}, such as a
     * bare repository or the Git directory of a submodule.
     */
    static void requireOutsideGitDirectory(Path path) throws IOException {
        for (Path name : path) {
            if (name.toString().equalsIgnoreCase(".git")) { // NOI18N
                throw new AccessDeniedException(path.toString(), null, "Writing in a Git directory is not allowed");
            }
        }
        for (Path folder = path; folder != null; folder = folder.getParent()) {
            if (Files.isRegularFile(folder.resolve("HEAD"), LinkOption.NOFOLLOW_LINKS) // NOI18N
                    && Files.isDirectory(folder.resolve("objects"), LinkOption.NOFOLLOW_LINKS) // NOI18N
                    && Files.isDirectory(folder.resolve("refs"), LinkOption.NOFOLLOW_LINKS)) { // NOI18N
                throw new AccessDeniedException(path.toString(), null, "Writing in a Git directory is not allowed");
            }
        }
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
        return withParent(resolved, (directory, name) -> read(new SecureFile(directory, name), start, limit),
                () -> readPortable(resolved, start, limit));
    }

    static String write(Path resolved, String content) throws IOException {
        return withParent(resolved, (directory, name) -> write(new SecureFile(directory, name), content),
                () -> writePortable(resolved, content));
    }

    // This fallback checks each component and refuses links, but cannot make the
    // checks and the open atomic. A concurrent rename can still redirect access.
    static String readPortable(Path file, int start, Integer limit) throws IOException {
        checkPortableParent(file);
        return read(new PortableFile(file), start, limit);
    }

    static String writePortable(Path file, String content) throws IOException {
        checkPortableParent(file);
        return write(new PortableFile(file), content);
    }

    private static String read(FileAccess file, int start, Integer limit) throws IOException {
        file.requireRegularFile();
        try (SeekableByteChannel channel = file.open(Set.of(StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS));
                Reader reader = Channels.newReader(channel, StandardCharsets.UTF_8)) {
            return read(reader, start, limit);
        }
    }

    /**
     * Returns {@code limit} lines (all when {@code null}) starting at the
     * 1-based line {@code start}.
     *
     * @throws TextTooLargeException if they are longer than {@link #MAX_TEXT_CHARS}
     */
    static String read(Reader reader, int start, Integer limit) throws IOException {
        Reader buffered = reader instanceof BufferedReader ? reader : new BufferedReader(reader);
        StringBuilder content = new StringBuilder();
        int line = 1;
        int ch;
        while ((ch = buffered.read()) != -1) {
            if (line >= start) {
                if (content.length() == MAX_TEXT_CHARS) {
                    throw new TextTooLargeException();
                }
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

    /**
     * Replaces the file's content, or creates the file. The content is written
     * to a new file beside it, with the file's permissions, then renamed over
     * it: a reader, the IDE or a build, never sees part of it, and a failed
     * write leaves the file as it was. The file is then a new one: a hard link
     * to it keeps the former content.
     *
     * @return the previous text, for the preview of the change, or {@code null}
     *         for a new file, one without UTF-8 text to read, or one too long to show
     */
    private static String write(FileAccess file, String content) throws IOException {
        ByteBuffer bytes = StandardCharsets.UTF_8.newEncoder().encode(CharBuffer.wrap(content));
        boolean exists;
        try {
            file.requireRegularFile();
            exists = true;
        } catch (NoSuchFileException ex) {
            exists = false;
        }
        String previous = null;
        if (exists) {
            try {
                previous = read(file, 1, null);
            } catch (AccessDeniedException | CharacterCodingException | TextTooLargeException ex) {
                // A write-only, non-UTF-8 or too long file has no text to show in the preview.
            }
        }
        FileAccess temporary = file.sibling("." + UUID.randomUUID() + TEMPORARY_SUFFIX);
        boolean moved = false;
        try {
            try (SeekableByteChannel channel = temporary.open(Set.of(StandardOpenOption.WRITE,
                    StandardOpenOption.CREATE_NEW, LinkOption.NOFOLLOW_LINKS))) {
                while (bytes.hasRemaining()) {
                    channel.write(bytes);
                }
            }
            if (exists) {
                temporary.copyPermissionsOf(file);
            }
            temporary.renameTo(file);
            moved = true;
        } finally {
            if (!moved) {
                temporary.deleteQuietly();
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

    /** The operations on one file of reading and writing it, with or without a secure directory. */
    private interface FileAccess {

        /** @throws NoSuchFileException if there is no such file */
        void requireRegularFile() throws IOException;

        SeekableByteChannel open(Set<OpenOption> options) throws IOException;

        /** The file of that name in the same folder. */
        FileAccess sibling(String name);

        /** Renames this file to the other, of the same folder, replacing it in one step. */
        void renameTo(FileAccess target) throws IOException;

        /** Gives this file the POSIX permissions of the other, where the file system has them. */
        void copyPermissionsOf(FileAccess other) throws IOException;

        void deleteQuietly();
    }

    /** A file opened from a handle of its folder: no component can be swapped. */
    private record SecureFile(SecureDirectoryStream<Path> directory, Path name) implements FileAccess {

        @Override
        public void requireRegularFile() throws IOException {
            BasicFileAttributes attributes = directory.getFileAttributeView(name,
                    BasicFileAttributeView.class, LinkOption.NOFOLLOW_LINKS).readAttributes();
            if (!attributes.isRegularFile()) {
                throw new AccessDeniedException(name.toString(), null, "A regular file is required");
            }
        }

        @Override
        public SeekableByteChannel open(Set<OpenOption> options) throws IOException {
            return directory.newByteChannel(name, options);
        }

        @Override
        public FileAccess sibling(String sibling) {
            return new SecureFile(directory, name.getFileSystem().getPath(sibling));
        }

        @Override
        public void renameTo(FileAccess target) throws IOException {
            // renameat: atomic, and relative to the folder's handle
            directory.move(name, directory, ((SecureFile) target).name());
        }

        @Override
        public void copyPermissionsOf(FileAccess other) throws IOException {
            PosixFileAttributeView source = ((SecureFile) other).posix();
            PosixFileAttributeView target = posix();
            if (source != null && target != null) {
                target.setPermissions(source.readAttributes().permissions());
            }
        }

        private PosixFileAttributeView posix() {
            return directory.getFileAttributeView(name, PosixFileAttributeView.class, LinkOption.NOFOLLOW_LINKS);
        }

        @Override
        public void deleteQuietly() {
            try {
                directory.deleteFile(name);
            } catch (IOException ex) {
                // Nothing was created, or it is gone.
            }
        }
    }

    /** A file opened by path, after {@link #checkPortableParent}. */
    private record PortableFile(Path file) implements FileAccess {

        @Override
        public void requireRegularFile() throws IOException {
            if (!Files.readAttributes(file, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS).isRegularFile()) {
                throw new AccessDeniedException(file.toString(), null, "A regular file is required");
            }
        }

        @Override
        public SeekableByteChannel open(Set<OpenOption> options) throws IOException {
            return Files.newByteChannel(file, options);
        }

        @Override
        public FileAccess sibling(String name) {
            return new PortableFile(file.resolveSibling(name));
        }

        @Override
        public void renameTo(FileAccess target) throws IOException {
            Path destination = ((PortableFile) target).file();
            try {
                Files.move(file, destination, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException ex) {
                Files.move(file, destination, StandardCopyOption.REPLACE_EXISTING);
            }
        }

        @Override
        public void copyPermissionsOf(FileAccess other) throws IOException {
            PosixFileAttributeView source = Files.getFileAttributeView(((PortableFile) other).file(),
                    PosixFileAttributeView.class, LinkOption.NOFOLLOW_LINKS);
            if (source != null) {
                Files.setPosixFilePermissions(file, source.readAttributes().permissions());
            }
        }

        @Override
        public void deleteQuietly() {
            try {
                Files.deleteIfExists(file);
            } catch (IOException ex) {
                // It is gone, or the folder refuses: nothing more to do.
            }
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
