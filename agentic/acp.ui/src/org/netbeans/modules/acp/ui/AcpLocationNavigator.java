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
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.swing.SwingUtilities;
import org.openide.awt.StatusDisplayer;
import org.openide.cookies.LineCookie;
import org.openide.cookies.OpenCookie;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;
import org.openide.loaders.DataObject;
import org.openide.loaders.DataObjectNotFoundException;
import org.openide.text.Line;
import org.openide.util.NbBundle;
import org.openide.util.RequestProcessor;

/**
 * Navigates the editor to a file path, optionally scrolling to a specific line.
 * Paths are resolved off the Event Dispatch Thread; the editor is then opened
 * on it, so the methods may be called from any thread.
 */
@NbBundle.Messages({
    "# {0} - path",
    "MSG_FileNotFound=File not found: {0}",
    "# {0} - path",
    "MSG_AmbiguousFile=Several files match {0}; use a more specific path."
})
public final class AcpLocationNavigator {

    private static final Logger LOG = Logger.getLogger(AcpLocationNavigator.class.getName());
    private static final RequestProcessor RESOLVER = new RequestProcessor(AcpLocationNavigator.class);

    private static final String NAV_PREFIX = "acp-nav:"; // NOI18N
    private static final Pattern SCHEME = Pattern.compile("[A-Za-z][A-Za-z0-9+.-]*:"); // NOI18N
    private static final Pattern WINDOWS_ROOT = Pattern.compile("[A-Za-z]:[\\\\/]"); // NOI18N
    /** {@code L12}, {@code L12-L20}, {@code L12C3} or {@code 12}. */
    private static final Pattern LINE_FRAGMENT = Pattern.compile("L?(\\d{1,9})(?:[-:C].*)?"); // NOI18N

    /** Directories holding build output or metadata, where a source file is not looked for. */
    private static final Set<String> SKIPPED_DIRECTORIES = Set.of(
            ".git", ".gradle", ".hg", ".idea", ".svn", "build", "node_modules", "target"); // NOI18N
    /** Bounds the search for a bare file name in a very large working directory. */
    private static final int MAX_VISITED_FILES = 500_000;

    private AcpLocationNavigator() {
    }

    /**
     * Opens the location a chat hyperlink points to: an {@code acp-nav:} link,
     * a {@code file:} URL or a relative path, each with an optional line.
     *
     * @param url           the raw hyperlink description
     * @param baseDirectory the directory relative paths are resolved against,
     *                      normally the session's working directory; may be {@code null}
     * @return {@code true} if the link names a file location and navigation started
     */
    public static boolean handleLink(String url, File baseDirectory) {
        Location location = parseLink(url);
        if (location == null) {
            return false;
        }
        navigateTo(location.path(), location.lineNumber(), baseDirectory);
        return true;
    }

    /**
     * Opens the file in the NetBeans editor and, if {@code lineNumber} is
     * provided, scrolls to that line and requests focus. A relative path that
     * does not exist under {@code baseDirectory} is looked for below it by its
     * trailing path elements, so {@code Foo.java} or {@code ui/Foo.java} is
     * found when only one file matches.
     *
     * @param path          absolute or relative file path
     * @param lineNumber    1-based line number, or {@code null} to just open
     * @param baseDirectory the directory relative paths are resolved against; may be {@code null}
     */
    public static void navigateTo(String path, Integer lineNumber, File baseDirectory) {
        RESOLVER.post(() -> {
            List<File> matches = resolve(path, baseDirectory);
            if (matches.size() == 1) {
                SwingUtilities.invokeLater(() -> open(matches.get(0), lineNumber));
            } else {
                StatusDisplayer.getDefault().setStatusText(matches.isEmpty()
                        ? Bundle.MSG_FileNotFound(path) : Bundle.MSG_AmbiguousFile(path));
            }
        });
    }

    /**
     * Finds the files a path refers to.
     *
     * @return no file, the single match, or two of several matches when the
     *         path is ambiguous
     */
    static List<File> resolve(String path, File baseDirectory) {
        String expanded = path.startsWith("~/") || path.startsWith("~\\") // NOI18N
                ? System.getProperty("user.home") + path.substring(1) : path; // NOI18N
        File file = new File(expanded);
        if (file.isAbsolute()) {
            return file.isFile() ? List.of(FileUtil.normalizeFile(file)) : List.of();
        }
        File base = baseDirectory != null ? baseDirectory : new File(System.getProperty("user.dir")); // NOI18N
        File candidate = new File(base, expanded);
        if (candidate.isFile()) {
            return List.of(FileUtil.normalizeFile(candidate));
        }
        return findBySuffix(base, expanded, 2);
    }

    static List<File> findBySuffix(File baseDirectory, String relativePath, int limit) {
        Path suffix;
        Path root;
        try {
            suffix = Path.of(relativePath).normalize();
            root = baseDirectory.toPath();
        } catch (InvalidPathException ex) {
            return List.of();
        }
        if (suffix.getFileName() == null || suffix.startsWith("..") || !Files.isDirectory(root)) { // NOI18N
            return List.of();
        }
        String fileName = suffix.getFileName().toString();
        List<File> found = new ArrayList<>();
        try {
            Files.walkFileTree(root, new SimpleFileVisitor<>() {
                private int visited;

                @Override
                public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                    return !dir.equals(root) && SKIPPED_DIRECTORIES.contains(dir.getFileName().toString())
                            ? FileVisitResult.SKIP_SUBTREE : FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                    if (++visited > MAX_VISITED_FILES) {
                        LOG.log(Level.FINE, "Stopped looking for {0} under {1}", new Object[]{relativePath, root}); // NOI18N
                        return FileVisitResult.TERMINATE;
                    }
                    if (attrs.isRegularFile() && file.getFileName().toString().equals(fileName)
                            && file.endsWith(suffix)) {
                        found.add(FileUtil.normalizeFile(file.toFile()));
                        if (found.size() >= limit) {
                            return FileVisitResult.TERMINATE;
                        }
                    }
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFileFailed(Path file, IOException ex) {
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException ex) {
            LOG.log(Level.FINE, "Failed to look for " + relativePath + " under " + root, ex); // NOI18N
        }
        return found;
    }

    private static void open(File file, Integer lineNumber) {
        FileObject fo = FileUtil.toFileObject(file);
        if (fo == null) {
            LOG.log(Level.WARNING, "navigateTo: file not found: {0}", file);
            return;
        }
        try {
            DataObject dob = DataObject.find(fo);
            if (lineNumber != null && lineNumber > 0) {
                LineCookie lc = dob.getLookup().lookup(LineCookie.class);
                if (lc != null) {
                    // LineCookie uses 0-based line indices
                    try {
                        Line line = lc.getLineSet().getCurrent(lineNumber - 1);
                        line.show(Line.ShowOpenType.OPEN, Line.ShowVisibilityType.FOCUS);
                        return;
                    } catch (IndexOutOfBoundsException ex) {
                        LOG.log(Level.FINE, "Line {0} is no longer in {1}", new Object[]{lineNumber, file});
                    }
                }
            }
            OpenCookie open = dob.getLookup().lookup(OpenCookie.class);
            if (open != null) {
                open.open();
            } else {
                LOG.log(Level.WARNING, "navigateTo: no OpenCookie for: {0}", file);
            }
        } catch (DataObjectNotFoundException ex) {
            LOG.log(Level.WARNING, "navigateTo: DataObject not found for: " + file, ex);
        }
    }

    /**
     * Parses a chat hyperlink into a file location:
     * <ul>
     * <li>{@code acp-nav:<path>} or {@code acp-nav:<path>:<line>}, see {@link #parseNavUrl};</li>
     * <li>{@code file:} URLs, with the line as a {@code #L12} fragment or a {@code :12} suffix;</li>
     * <li>relative paths without a scheme, such as {@code src/Foo.java#L12}.</li>
     * </ul>
     * Other links ({@code http:}, {@code mailto:}, page anchors) give {@code null}.
     */
    static Location parseLink(String url) {
        if (url == null || url.isEmpty()) {
            return null;
        }
        if (url.startsWith(NAV_PREFIX)) {
            return parseNavUrl(url);
        }
        if (url.regionMatches(true, 0, "file:", 0, 5)) { // NOI18N
            return parseFileUrl(url.substring(5));
        }
        if (url.startsWith("#") || url.startsWith("//") // NOI18N
                || SCHEME.matcher(url).lookingAt() && !WINDOWS_ROOT.matcher(url).lookingAt()) {
            return null;
        }
        return parsePathWithFragment(url);
    }

    /**
     * Parses an {@code acp-nav:} hyperlink URL.
     * <p>
     * URL format: {@code acp-nav:<path>} or {@code acp-nav:<path>:<line>}
     * where {@code <line>} is the last colon-delimited token and is a positive
     * integer.
     */
    static Location parseNavUrl(String url) {
        if (url == null || !url.startsWith(NAV_PREFIX)) {
            return null;
        }
        return splitLine(url.substring(NAV_PREFIX.length()));
    }

    private static Location parseFileUrl(String rest) {
        if (rest.startsWith("//")) { // NOI18N
            int slash = rest.indexOf('/', 2);
            String authority = slash < 0 ? rest.substring(2) : rest.substring(2, slash);
            if (!authority.isEmpty() && !"localhost".equalsIgnoreCase(authority)) { // NOI18N
                return null;
            }
            rest = slash < 0 ? "" : rest.substring(slash);
        }
        if (rest.length() > 1 && rest.charAt(0) == '/' && WINDOWS_ROOT.matcher(rest).region(1, rest.length()).lookingAt()) {
            rest = rest.substring(1); // file:///C:/src/Foo.java
        }
        return parsePathWithFragment(rest);
    }

    private static Location parsePathWithFragment(String url) {
        int hash = url.indexOf('#');
        Location location = splitLine(decode(hash < 0 ? url : url.substring(0, hash)));
        if (location == null || hash < 0) {
            return location;
        }
        Matcher fragment = LINE_FRAGMENT.matcher(url.substring(hash + 1));
        if (fragment.matches()) {
            Integer line = positive(fragment.group(1));
            if (line != null) {
                return new Location(location.path(), line);
            }
        }
        return location;
    }

    /** Splits a trailing {@code :<line>} off a path. */
    private static Location splitLine(String rest) {
        Integer lineNumber = null;
        String path = rest;
        int lastColon = rest.lastIndexOf(':');
        if (lastColon > 0) {
            lineNumber = positive(rest.substring(lastColon + 1));
            if (lineNumber != null) {
                path = rest.substring(0, lastColon);
            }
        }
        return path.isEmpty() ? null : new Location(path, lineNumber);
    }

    private static Integer positive(String number) {
        try {
            int n = Integer.parseInt(number);
            return n > 0 ? n : null;
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private static String decode(String path) {
        try {
            // URLDecoder would turn '+' into a space, which is only right in form data
            return URLDecoder.decode(path.replace("+", "%2B"), StandardCharsets.UTF_8); // NOI18N
        } catch (IllegalArgumentException ex) {
            return path;
        }
    }

    record Location(String path, Integer lineNumber) { }
}
