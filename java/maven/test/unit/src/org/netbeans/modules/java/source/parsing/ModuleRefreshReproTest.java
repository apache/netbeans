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
package org.netbeans.modules.java.source.parsing;

import com.sun.tools.javac.api.JavacTaskImpl;
import com.sun.tools.javac.code.Symbol;
import com.sun.tools.javac.model.JavacElements;
import java.beans.PropertyChangeListener;
import java.io.File;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import javax.swing.event.ChangeListener;
import javax.tools.Diagnostic;
import javax.tools.DiagnosticListener;
import javax.tools.JavaFileObject;
import javax.tools.JavaFileManager;
import javax.tools.StandardLocation;
import javax.tools.ToolProvider;
import org.netbeans.api.java.classpath.ClassPath;
import org.netbeans.api.java.classpath.JavaClassPathConstants;
import org.netbeans.api.java.platform.JavaPlatform;
import org.netbeans.api.java.project.JavaProjectConstants;
import org.netbeans.api.java.source.ClasspathInfo;
import org.netbeans.api.java.source.SourceUtils;
import org.netbeans.api.java.source.TestUtilities;
import org.netbeans.api.project.FileOwnerQuery;
import org.netbeans.api.project.Project;
import org.netbeans.api.project.Sources;
import org.netbeans.junit.NbTestCase;
import org.netbeans.modules.java.api.common.TestJavaPlatform;
import org.netbeans.modules.java.platform.implspi.JavaPlatformProvider;
import org.netbeans.modules.java.source.indexing.JavaIndex;
import org.netbeans.modules.java.source.usages.ClassIndexManager;
import org.netbeans.modules.java.source.usages.ClassIndexManagerEvent;
import org.netbeans.modules.java.source.usages.ClassIndexManagerListener;
import org.netbeans.modules.java.source.usages.ClasspathInfoAccessor;
import org.netbeans.modules.parsing.api.indexing.IndexingManager;
import org.netbeans.modules.parsing.spi.indexing.ErrorsCache;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;
import org.openide.filesystems.test.TestFileUtils;
import org.openide.util.test.MockLookup;

/**
 * Ground-truth test for https://github.com/apache/netbeans/issues/6725 :
 * a maven project with a {@code module-info.java} in the main source root
 * (and none in the test source root). After a method is renamed in the main
 * class, the (saved) test file must not show "cannot find symbol" anymore -
 * the main class must be resolved from the refreshed index, not from the
 * stale {@code target/classes}.
 *
 * <p>The test uses the real maven classpath provider, the real indexer and
 * the real (foreground, i.e. editor-like) {@link JavacParser} for the test
 * file. It is placed in the {@code org.netbeans.modules.java.source.parsing}
 * package in order to use the same task creation path as the editor.
 *
 * @author mbien
 */
public class ModuleRefreshReproTest extends NbTestCase {

    public ModuleRefreshReproTest(String name) {
        super(name);
    }

    private static final String POM =
            """
            <project xmlns='http://maven.apache.org/POM/4.0.0'>
                <modelVersion>4.0.0</modelVersion>
                <groupId>grp</groupId>
                <artifactId>art</artifactId>
                <packaging>jar</packaging>
                <version>1.0-SNAPSHOT</version>
                <name>Test</name>
                <properties>
                    <maven.compiler.source>11</maven.compiler.source>
                    <maven.compiler.target>11</maven.compiler.target>
                </properties>
            </project>
            """;

    private static final String MODULE_INFO = 
            """
            module test.module {
                requires java.base;
            }
            """;

    private static final String MAIN_OLD =
            """
            package bugs.refresh;
            public class RefreshBug {
                public static void oldMethod() {
                    System.out.println("Hello There!");
                }
            }
            """;
    private static final String MAIN_NEW =
            """
            package bugs.refresh;
            public class RefreshBug {
                public static void newMethod() {
                    System.out.println("Hello There!");
                }
            }
            """;
    private static final String TEST_OLD =
            """
            package bugs.refresh;
            public class RefreshBugTest {
                public static void run() {
                    RefreshBug.oldMethod();
                }
            }
            """;
    private static final String TEST_NEW =
            """
            package bugs.refresh;
            public class RefreshBugTest {
                public static void run() {
                    RefreshBug.newMethod();
                }
            }
            """;

    private FileObject d;
    private FileObject srcMain;
    private FileObject srcTest;
    private FileObject mainFile;
    private FileObject testFile;
    private FileObject targetClasses;
    private boolean modular;
    private LogCapture setupLogCapture;

    public void testModularResolutionAfterRename() throws Exception {
        setup(true);
        doRepro();
    }

    public void testNonModularResolutionAfterRename() throws Exception {
        setup(false);
        doRepro();
    }

    private void setup(boolean modular) throws Exception {
        this.modular = modular;
        clearWorkDir();
        // NOTE: do NOT wipe the index cache folder (/tmp/nbcache/index) here.
        // The DefaultCacheFolderProvider singleton keeps the sN<->root "segments"
        // mapping in memory; wiping the on-disk "segments" file desynchronizes it
        // and breaks JavaIndex.getSourceRootForClassFolder (the reverse mapping),
        // which in turn makes SourceUtils.getModuleName return null for the index
        // folder and the module path collapses to empty. The work dir (and hence
        // the root URLs and their index folders) is already unique per run, so no
        // stale index state can leak in.
        d = FileUtil.toFileObject(getWorkDir());
        System.setProperty("test.reload.sync", "true");
        MockLookup.setInstances(new MockJPProvider());

        TestFileUtils.writeFile(d, "pom.xml", POM);
        srcMain = FileUtil.createFolder(d, "src/main/java");
        srcTest = FileUtil.createFolder(d, "src/test/java");
        if (modular) {
            TestFileUtils.writeFile(srcMain, "module-info.java", MODULE_INFO);
        }
        mainFile = TestFileUtils.writeFile(srcMain, "bugs/refresh/RefreshBug.java", MAIN_OLD);
        testFile = TestFileUtils.writeFile(srcTest, "bugs/refresh/RefreshBugTest.java", TEST_OLD);

        // load the project and trigger the filesystem listener on the source groups
        Project prj = FileOwnerQuery.getOwner(srcMain);
        assertNotNull("project must be found", prj);
        prj.getLookup().lookup(Sources.class).getSourceGroups(JavaProjectConstants.SOURCES_TYPE_JAVA);

        // "previous build": target/classes is in sync with the old sources
        targetClasses = FileUtil.createFolder(FileUtil.createFolder(d, "target"), "classes");
        compileMain();
        setupLogCapture = LogCapture.start();
        FileUtil.refreshFor(FileUtil.toFile(d));
    }

    private void compileMain() throws Exception {
        List<String> args = new ArrayList<>();
        args.add("-d");
        args.add(FileUtil.toFile(targetClasses).getPath());
        if (modular) {
            args.add(FileUtil.toFile(srcMain.getFileObject("module-info.java")).getPath());
        }
        args.add(FileUtil.toFile(mainFile).getPath());
        int rc = ToolProvider.getSystemJavaCompiler().run(System.in, System.out, System.err, args.toArray(String[]::new));
        assertEquals("javac must succeed", 0, rc);
    }

    private void doRepro() throws Exception {
        String mode = modular ? "MODULAR" : "NON-MODULAR";
        System.out.println("[maven-repro] ===== " + mode + " =====");

        // 1. make sure both roots are indexed (explicit + full rescan:
        //    the FSL-driven auto-reindex is flaky in headless unit tests)
        LogCapture capture = LogCapture.start();
        try {
            IndexingManager.getDefault().refreshIndexAndWait(srcMain.toURL(), null, true);
            IndexingManager.getDefault().refreshIndexAndWait(srcTest.toURL(), null, true);
        } finally {
            capture.report("initial index");
        }
        assertIndex("initial index", "oldMethod", "newMethod");
        indexState("after initial index");
        System.out.println("[maven-repro] index folders: main=" + indexFolder(srcMain)
                + " test=" + indexFolder(srcTest));

        // the single ClasspathInfo the editor caches for the test file
        ClasspathInfo cpInfo = ClasspathInfo.create(testFile);
        printPaths(cpInfo);
        final long[] t0 = new long[1];
        ClassListener ciListener = new ClassListener(cpInfo, t0);
        cpInfo.addChangeListener(ciListener);
        ClassIndexManagerListener cil = new ClassIndexManagerListener() {
            @Override
            public void classIndexAdded(ClassIndexManagerEvent event) {
                System.out.println("[maven-repro] classIndexAdded at +" + (System.currentTimeMillis() - t0[0]) + " ms roots=" + event.getRoots());
            }

            @Override
            public void classIndexRemoved(ClassIndexManagerEvent event) {
                System.out.println("[maven-repro] classIndexRemoved at +" + (System.currentTimeMillis() - t0[0]) + " ms roots=" + event.getRoots());
            }
        };
        ClassIndexManager.getDefault().addClassIndexManagerListener(cil);

        // 2. baseline parse before the rename: clean
        assertEquals("baseline parse must be clean", 0, parseTestFile("baseline", cpInfo));

        // 3. the rename refactoring renames oldMethod to newMethod in main and test
        LogCapture capture2 = LogCapture.start();
        try {
            Files.write(FileUtil.toFile(mainFile).toPath(), MAIN_NEW.getBytes(StandardCharsets.UTF_8));
            Files.write(FileUtil.toFile(testFile).toPath(), TEST_NEW.getBytes(StandardCharsets.UTF_8));
            FileUtil.refreshFor(FileUtil.toFile(mainFile), FileUtil.toFile(testFile));
            t0[0] = System.currentTimeMillis();

            // 4. the editor re-parses the test file right away - the index is
            //    still stale
            System.out.println("[maven-repro] sig state at parse#1: " + sigState());
            int errors1 = parseTestFile("parse#1 (right after rename)", cpInfo);
            System.out.println("[maven-repro] parse#1 reported " + errors1 + " error(s)");
            indexState("after parse#1");

            // 5. the IDE incrementally reindexes the modified files (FSL driven
            //    in the real IDE; explicit + full rescan here for determinism,
            //    because the FSL auto-reindex is flaky in headless unit tests)
            IndexingManager.getDefault().refreshAllIndices(false, true,
                    FileUtil.toFile(mainFile), FileUtil.toFile(testFile));
            long waited = System.currentTimeMillis() - t0[0];
            System.out.println("[maven-repro] reindex finished at +" + waited + " ms");
            indexState("after reindex");
            assertEquals(mode + ": main index must be refreshed after reindex", "FRESH (newMethod)", sigState());
            // the test root itself must have been indexed as well: if it is
            // not (e.g. because a classpath is flagged INCOMPLETE and the root
            // is skipped by the indexing code), the test sig stays missing /
            // stale and the editor is never re-validated
            assertEquals(mode + ": test index must be refreshed after reindex",
                    "FRESH (newMethod)", testSigState());

            // 6. the editor re-parses the test file again: no "cannot find symbol"
            assertEquals(mode + ": parse after reindex must be clean", 0,
                    parseTestFile("parse#2 (after reindex)", cpInfo));
        } finally {
            capture2.report("reindex");
        }

        ClassIndexManager.getDefault().removeClassIndexManagerListener(cil);
        cpInfo.removeChangeListener(ciListener);
        setupLogCapture.reportFiltered("setup FSL (whole test)");
    }

    /**
     * Reports only the indexer decisions (which roots were indexed, which
     * were ignored and why) from the capture that was active since setup.
     */
    private static final String[] INDEX_DECISIONS = {
        "index(", "index suplementary", "Ignoring", "sourcepath",
        "Using binaries", "WARNING", "SEVERE", "FileListWork",
        "complete indexing", "Complete indexing", "Indexing of:",
    };

    private static boolean isIndexDecision(String line) {
        for (String s : INDEX_DECISIONS) {
            if (line.contains(s)) {
                return true;
            }
        }
        return false;
    }

    private File sigFile() throws Exception {
        return new File(JavaIndex.getClassFolder(srcMain.toURL()), "bugs/refresh/RefreshBug.sig");
    }

    /**
     * Reads a .sig file tolerantly: the files start with the class file
     * magic (0xCAFEBABE) and otherwise contain raw class-file-like bytes,
     * so they are not valid strict UTF-8.
     */
    private static String readSig(File sig) throws Exception {
        return new String(Files.readAllBytes(sig.toPath()), StandardCharsets.UTF_8);
    }

    private String sigState() throws Exception {
        File sig = sigFile();
        if (!sig.isFile()) {
            return "missing";
        }
        String content = readSig(sig);
        if (content.contains("newMethod")) {
            return "FRESH (newMethod)";
        }
        if (content.contains("oldMethod")) {
            return "STALE (oldMethod)";
        }
        return "unknown";
    }

    private String indexFolder(FileObject root) {
        try {
            File f = JavaIndex.getClassFolder(root.toURL());
            return f == null ? "null" : f.getPath();
        } catch (Exception e) {
            return "n/a (" + e.getMessage() + ")";
        }
    }

    private String testSigState() throws Exception {
        File classFolder = JavaIndex.getClassFolder(srcTest.toURL());
        if (classFolder == null) {
            return "no index";
        }
        File sig = new File(classFolder, "bugs/refresh/RefreshBugTest.sig");
        if (!sig.isFile()) {
            return "missing";
        }
        String content = readSig(sig);
        if (content.contains("newMethod")) {
            return "FRESH (newMethod)";
        }
        if (content.contains("oldMethod")) {
            return "STALE (oldMethod)";
        }
        return "unknown";
    }

    private void indexState(String label) throws Exception {
        System.out.println("[maven-repro] " + label + ": main indexed=" + JavaIndex.hasSourceCache(srcMain.toURL(), false)
                + " initialized=" + JavaIndex.hasSourceCache(srcMain.toURL(), true)
                + " inError=" + ErrorsCache.isInError(srcMain, true)
                + " srcAttr=" + JavaIndex.getAttribute(srcMain.toURL(), "source", null)
                + " dirtyAttr=" + JavaIndex.getAttribute(srcMain.toURL(), "dirty", null)
                + "; test indexed=" + JavaIndex.hasSourceCache(srcTest.toURL(), false)
                + " initialized=" + JavaIndex.hasSourceCache(srcTest.toURL(), true)
                + " inError=" + ErrorsCache.isInError(srcTest, true)
                + " srcAttr=" + JavaIndex.getAttribute(srcTest.toURL(), "source", null)
                + " dirtyAttr=" + JavaIndex.getAttribute(srcTest.toURL(), "dirty", null)
                + "; test sig=" + testSigState());
        cpFlags(label, "main", srcMain);
        cpFlags(label, "test", srcTest);
        muxProbe(label, "main", srcMain);
        muxProbe(label, "test", srcTest);
    }

    /**
     * Prints the flags of every classpath type registered for the given root.
     * A root with an INCOMPLETE classpath is not indexed (isIncompleteRoot).
     */
    private void cpFlags(String label, String which, FileObject root) {
        String[] types = {
            ClassPath.BOOT, ClassPath.COMPILE, ClassPath.SOURCE,
            JavaClassPathConstants.MODULE_BOOT_PATH,
            JavaClassPathConstants.MODULE_COMPILE_PATH,
            JavaClassPathConstants.MODULE_CLASS_PATH,
        };
        StringBuilder sb = new StringBuilder();
        for (String type : types) {
            ClassPath cp = ClassPath.getClassPath(root, type);
            sb.append(" ").append(type).append("=")
                    .append(cp == null ? "null"
                            : cp.getClass().getSimpleName()
                                    + "/" + implName(cp)
                                    + (cp.getFlags().isEmpty() ? "" : cp.getFlags().toString()));
        }
        System.out.println("[maven-repro] " + label + ": cpflags " + which + ":" + sb);
    }

    /**
     * Name of the underlying {@link org.netbeans.spi.java.classpath.ClassPathImplementation}.
     */
    private String implName(ClassPath cp) {
        Object impl = implOf(cp);
        return impl == null ? "nofield:" + cp.getClass().getName() : impl.getClass().getName();
    }

    /**
     * The underlying implementation of a classpath wrapper (the private
     * {@code impl} field), walking the superclass chain.
     */
    private Object implOf(ClassPath cp) {
        for (Class<?> c = cp.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            try {
                java.lang.reflect.Field f = c.getDeclaredField("impl");
                f.setAccessible(true);
                return f.get(cp);
            } catch (NoSuchFieldException nsfe) {
                // next superclass
            } catch (Exception e) {
                return null;
            }
        }
        return null;
    }

    /**
     * For a multiplex (selector-based) classpath, prints which implementation is
     * active and, for module-info-based implementations, its completeness state.
     */
    private void muxProbe(String label, String which, FileObject root) {
        String[] types = { ClassPath.BOOT, ClassPath.COMPILE };
        for (String type : types) {
            ClassPath cp = ClassPath.getClassPath(root, type);
            if (cp == null) {
                continue;
            }
            try {
                Object impl = implOf(cp);
                if (impl == null || !"org.netbeans.spi.java.classpath.support.MuxClassPathImplementation".equals(impl.getClass().getName())) {
                    continue;
                }
                java.lang.reflect.Field sf = impl.getClass().getDeclaredField("selector");
                sf.setAccessible(true);
                org.netbeans.spi.java.classpath.support.ClassPathSupport.Selector sel =
                        (org.netbeans.spi.java.classpath.support.ClassPathSupport.Selector) sf.get(impl);
                ClassPath active = sel.getActiveClassPath();
                Object aimpl = implOf(active);
                StringBuilder sb = new StringBuilder();
                sb.append("[maven-repro] ").append(label).append(": muxprobe ").append(which).append(' ')
                        .append(type).append(": active=").append(aimpl == null ? "null" : aimpl.getClass().getName());
                if (aimpl != null) {
                    sb.append(" flags=").append(active.getFlags());
                    for (String fn : new String[] { "incomplete", "moduleInfos", "sources", "userModules", "base", "systemModules", "compilerOptions" }) {
                        try {
                            java.lang.reflect.Field ff = fieldOf(aimpl.getClass(), fn);
                            ff.setAccessible(true);
                            Object v = ff.get(aimpl);
                            if (v instanceof ClassPath classPath) {
                                v = classPath.entries().stream()
                                        .map((org.netbeans.api.java.classpath.ClassPath.Entry e) -> e.getURL())
                                        .toList();
                            } else if (v instanceof java.util.concurrent.atomic.AtomicReference) {
                                Object inner = ((java.util.concurrent.atomic.AtomicReference<?>) v).get();
                                v = inner == null ? "null" : String.valueOf(inner);
                            }
                            sb.append(" ").append(fn).append('=').append(v);
                        } catch (Exception e) {
                            // no such field
                        }
                    }
                }
                System.out.println(sb);
            } catch (Exception e) {
                System.out.println("[maven-repro] " + label + ": muxprobe " + which + " " + type + ": ERR " + e);
            }
        }
    }

    private static java.lang.reflect.Field fieldOf(Class<?> c, String name) throws NoSuchFieldException {
        for (Class<?> cc = c; cc != null && cc != Object.class; cc = cc.getSuperclass()) {
            try {
                return cc.getDeclaredField(name);
            } catch (NoSuchFieldException nsfe) {
                // next superclass
            }
        }
        throw new NoSuchFieldException(name);
    }

    /**
     * Captures FINE+ log records of the indexing modules for diagnosis.
     */
    private static final class LogCapture {
        private final java.util.logging.Handler handler;
        private final List<String> lines = new ArrayList<>();

        private List<String> snapshot() {
            synchronized (lines) {
                return new ArrayList<>(lines);
            }
        }

        private LogCapture() {
            handler = new java.util.logging.Handler() {
                @Override
                public void publish(java.util.logging.LogRecord record) {
                    if (record.getLevel().intValue() >= java.util.logging.Level.FINE.intValue()) {
                        String msg = record.getMessage();
                        Object[] params = record.getParameters();
                        if (params != null && params.length > 0 && msg != null) {
                            try {
                                msg = java.text.MessageFormat.format(msg, params);
                            } catch (IllegalArgumentException e) {
                                // keep the template
                            }
                        }
                        synchronized (lines) {
                            lines.add(record.getLevel() + " " + record.getLoggerName()
                                    + ": " + msg
                                    + (record.getThrown() != null ? " " + record.getThrown() : ""));
                        }
                    }
                }

                @Override
                public void flush() {
                }

                @Override
                public void close() {
                }
            };
        }

        static LogCapture start() {
            LogCapture c = new LogCapture();
            java.util.logging.Logger.getLogger("org.netbeans.modules.java.source.indexing")
                    .setLevel(java.util.logging.Level.FINE);
            java.util.logging.Logger.getLogger("org.netbeans.modules.parsing.impl.indexing")
                    .setLevel(java.util.logging.Level.FINE);
            java.util.logging.Logger.getLogger("org.netbeans.modules.java.source.indexing")
                    .addHandler(c.handler);
            java.util.logging.Logger.getLogger("org.netbeans.modules.parsing.impl.indexing")
                    .addHandler(c.handler);
            return c;
        }

        void report(String label) {
            handler.close();
            java.util.logging.Logger.getLogger("org.netbeans.modules.java.source.indexing")
                    .removeHandler(handler);
            java.util.logging.Logger.getLogger("org.netbeans.modules.parsing.impl.indexing")
                    .removeHandler(handler);
            List<String> snap = snapshot();
            for (String l : snap) {
                System.out.println("  [maven-repro][log:" + label + "] " + l);
            }
        }

        /**
         * Like {@link #report}, but prints only the given decision lines
         * and keeps the capture running.
         */
        void reportFiltered(String label) {
            handler.close();
            java.util.logging.Logger.getLogger("org.netbeans.modules.java.source.indexing")
                    .removeHandler(handler);
            java.util.logging.Logger.getLogger("org.netbeans.modules.parsing.impl.indexing")
                    .removeHandler(handler);
            List<String> snap = snapshot();
            List<String> selected = new ArrayList<>();
            for (String l : snap) {
                if (isIndexDecision(l) || snap.size() < 300) {
                    selected.add(l);
                }
            }
            System.out.println("  [maven-repro][log:" + label + "] captured=" + snap.size() + " shown=" + selected.size());
            for (String l : selected) {
                System.out.println("  [maven-repro][log:" + label + "] " + l);
            }
        }
    }

    /**
     * Records when the ClasspathInfo fires a change - the same signal that
     * invalidates a cached {@link JavacParser} and triggers an editor reparse.
     */
    private static final class ClassListener implements ChangeListener {
        private final ClasspathInfo cpInfo;
        private final long[] t0;

        ClassListener(ClasspathInfo cpInfo, long[] t0) {
            this.cpInfo = cpInfo;
            this.t0 = t0;
        }

        @Override
        public void stateChanged(javax.swing.event.ChangeEvent e) {
            System.out.println("[maven-repro] ClasspathInfo CHANGED at +" + (System.currentTimeMillis() - t0[0]) + " ms (cpInfo=" + cpInfo + ")");
        }
    }

    private void assertIndex(String phase, String expected, String unexpected) throws Exception {
        File classFolder = JavaIndex.getClassFolder(srcMain.toURL());
        assertNotNull(phase + ": index class folder of " + srcMain + " not found", classFolder);
        File sig = new File(classFolder, "bugs/refresh/RefreshBug.sig");
        assertTrue(phase + ": " + sig + " not found", sig.isFile());
        String content = readSig(sig);
        assertTrue(phase + ": index must contain " + expected, content.contains(expected));
        assertFalse(phase + ": index must not contain " + unexpected, content.contains(unexpected));
        assertFalse(phase + ": indexing is in error", ErrorsCache.isInError(srcMain, true));
    }

    /**
     * @return the number of error diagnostics of the parse
     */
    private int parseTestFile(String label, ClasspathInfo cpInfo) throws Exception {
        System.out.println("[maven-repro] --- " + label + " ---");

        // what the file manager serves for the main class, per location:
        for (ClasspathInfo.PathKind kind : new ClasspathInfo.PathKind[] {ClasspathInfo.PathKind.MODULE_COMPILE, ClasspathInfo.PathKind.MODULE_CLASS}) {
            for (ClassPath.Entry e : ClasspathInfoAccessor.getINSTANCE().getCachedClassPath(cpInfo, kind).entries()) {
                URL u = e.getURL();
                System.out.println("  [maven-repro] cached " + kind + " entry " + u
                        + " -> getModuleName=" + SourceUtils.getModuleName(u)
                        + " [getSourceRootForClassFolder=" + JavaIndex.getSourceRootForClassFolder(u)
                        + (JavaIndex.getSourceRootForClassFolder(u) != null
                            ? " hasSourceCache=" + JavaIndex.hasSourceCache(JavaIndex.getSourceRootForClassFolder(u), false)
                            + " modNameAttr=" + JavaIndex.getAttribute(JavaIndex.getSourceRootForClassFolder(u), JavaIndex.ATTR_MODULE_NAME, null)
                            : "")
                        + " getClassFolder(srcMain)=" + indexFolder(srcMain) + "]");
            }
        }
        JavaFileManager fm = ClasspathInfoAccessor.getINSTANCE().createFileManager(cpInfo, "11");
        for (Set<? extends JavaFileManager.Location> mods : fm.listLocationsForModules(StandardLocation.MODULE_PATH)) {
            for (JavaFileManager.Location l : mods) {
                JavaFileObject cls = fm.getJavaFileForInput(l, "bugs.refresh.RefreshBug", JavaFileObject.Kind.CLASS);
                System.out.println("  [maven-repro] MODULE_PATH module=" + fm.inferModuleName(l)
                        + " -> " + (cls == null ? "null" : cls.toUri()));
            }
        }
        JavaFileObject onCp = fm.getJavaFileForInput(StandardLocation.CLASS_PATH, "bugs.refresh.RefreshBug", JavaFileObject.Kind.CLASS);
        System.out.println("  [maven-repro] CLASS_PATH -> " + (onCp == null ? "null" : onCp.toUri()));
        JavaFileObject onSrc = fm.getJavaFileForInput(StandardLocation.SOURCE_PATH, "bugs.refresh.RefreshBug", JavaFileObject.Kind.SOURCE);
        System.out.println("  [maven-repro] SOURCE_PATH -> " + (onSrc == null ? "null" : onSrc.toUri()));

        // the actual editor parse:
        JavaFileObject testJfo = FileObjects.sourceFileObject(testFile, srcTest);
        List<Diagnostic<? extends JavaFileObject>> diags = new ArrayList<>();
        DiagnosticListener<JavaFileObject> listener = diags::add;
        JavacTaskImpl jt = JavacParser.createJavacTask(testFile, List.of(testJfo), srcTest, cpInfo, null, listener, false);
        jt.parse();
        jt.enter();
        jt.analyze();

        for (Diagnostic<? extends JavaFileObject> diag : diags) {
            System.out.println("  [maven-repro] " + diag.getKind() + " " + diag.getLineNumber() + ": " + diag.getMessage(null));
        }
        printResolvedSymbol(jt);

        int errors = 0;
        for (Diagnostic<? extends JavaFileObject> diag : diags) {
            if (diag.getKind() == Diagnostic.Kind.ERROR) {
                errors++;
            }
        }
        return errors;
    }

    private void printResolvedSymbol(JavacTaskImpl jt) {
        JavacElements elements = JavacElements.instance(jt.getContext());
        Symbol.ClassSymbol cls = elements.getTypeElement("bugs.refresh.RefreshBug");
        if (cls == null) {
            System.out.println("  [maven-repro] class RefreshBug not found in symbol table");
            return;
        }
        URI origin = cls.sourcefile != null ? cls.sourcefile.toUri() : null;
        System.out.println("  [maven-repro] RefreshBug resolved from: " + origin);
    }

    private void printPaths(ClasspathInfo cpInfo) {
        for (ClasspathInfo.PathKind kind : new ClasspathInfo.PathKind[] {
                ClasspathInfo.PathKind.SOURCE,
                ClasspathInfo.PathKind.COMPILE,
                ClasspathInfo.PathKind.MODULE_COMPILE,
                ClasspathInfo.PathKind.MODULE_CLASS,
                ClasspathInfo.PathKind.MODULE_BOOT,
                ClasspathInfo.PathKind.MODULE_SOURCE,
        }) {
            ClassPath cp = cpInfo.getClassPath(kind);
            List<String> roots = new ArrayList<>();
            if (cp != null) {
                for (ClassPath.Entry e : cp.entries()) {
                    roots.add(e.getURL().getPath());
                }
            }
            System.out.println("  [maven-repro] " + kind + " = " + roots);
        }
    }

    private static final class MockJPProvider implements JavaPlatformProvider {
        private final JavaPlatform jp;

        MockJPProvider() throws Exception {
            jp = Optional.ofNullable(TestUtilities.getJava9Home())
                    .map((jh) -> TestJavaPlatform.createModularPlatform(jh))
                    .orElse(null);
        }

        @Override
        public JavaPlatform[] getInstalledPlatforms() {
            return jp != null ?
                    new JavaPlatform[] {jp} :
                    new JavaPlatform[0];
        }

        @Override
        public JavaPlatform getDefaultPlatform() {
            return jp;
        }

        @Override
        public void addPropertyChangeListener(PropertyChangeListener listener) {
        }

        @Override
        public void removePropertyChangeListener(PropertyChangeListener listener) {
        }
    }
}
