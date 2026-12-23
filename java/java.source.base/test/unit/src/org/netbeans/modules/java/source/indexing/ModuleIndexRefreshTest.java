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
package org.netbeans.modules.java.source.indexing;

import java.io.File;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import javax.swing.event.ChangeListener;
import javax.tools.ToolProvider;
import org.netbeans.api.java.classpath.ClassPath;
import org.netbeans.api.java.platform.JavaPlatformManager;
import org.netbeans.api.java.source.ClasspathInfo;
import org.netbeans.api.java.source.SourceUtilsTestUtil;
import org.netbeans.api.java.source.TestUtilities;
import org.netbeans.junit.NbTestCase;
import org.netbeans.modules.java.source.usages.ClasspathInfoAccessor;
import org.netbeans.modules.parsing.api.indexing.IndexingManager;
import org.netbeans.modules.parsing.spi.indexing.ErrorsCache;
import org.netbeans.spi.java.classpath.support.ClassPathSupport;
import org.netbeans.spi.java.queries.BinaryForSourceQueryImplementation2;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;

import javax.tools.JavaFileManager;
import javax.tools.JavaFileObject;
import javax.tools.StandardLocation;

/**
 * Diagnostic test for https://github.com/apache/netbeans/issues/6725 :
 * runs the <b>real</b> indexer ({@link JavaCustomIndexer}) on a main source
 * root that has a {@code module-info.java} (classpath setup mimicking what the
 * maven plugin provides for the main source group: the output directory is on
 * the compile path and on the module compile path) and checks that after a
 * source change (e.g. a method rename) the index class folder of the root is
 * refreshed, as it is for a non-modular source root.
 *
 * @author mbien
 */
public class ModuleIndexRefreshTest extends NbTestCase {

    public ModuleIndexRefreshTest(String name) {
        super(name);
    }

    private static final String MODULE_INFO = "module m.test { requires java.base; }\n";
    private static final String MAIN_OLD = "package demo;\npublic class Main {\n    public static void oldMethod() {}\n}\n";
    private static final String MAIN_NEW = "package demo;\npublic class Main {\n    public static void newMethod() {}\n}\n";

    private FileObject src;
    private FileObject buildRoot;
    private FileObject cache;
    private FileObject mainJava;
    private boolean modular;

    private final BinQuery binQuery = new BinQuery();

    /**
     * BFSQ mimicking the maven one: the binary root of the source root is the
     * output directory; {@code preferBinaries()} is <b>false</b> (the maven
     * implementation does not prefer binaries, so the indexer compiles the
     * sources into the index class folder).
     */
    private final class BinQuery implements BinaryForSourceQueryImplementation2<URL> {
        URL source;
        URL binary;

        @Override
        public URL findBinaryRoots2(URL sourceRoot) {
            return source != null && source.equals(sourceRoot) ? binary : null;
        }

        @Override
        public URL[] computeRoots(URL result) {
            return new URL[] {binary};
        }

        @Override
        public boolean computePreferBinaries(URL result) {
            return false;
        }

        @Override
        public void computeChangeListener(URL value, boolean add, ChangeListener l) {
        }
    }

    public void testModularIndexRefreshed() throws Exception {
        setUp(true);
        initialIndex();
        assertIndexMethod("initial index must contain oldMethod", "oldMethod", "newMethod");

        // the user renames oldMethod to newMethod in the source (target/classes stays stale)
        TestUtilities.copyStringToFile(mainJava, MAIN_NEW);

        reindex();
        assertIndexMethod("reindex after rename must refresh the index", "newMethod", "oldMethod");
        assertResolutionNotStale();
    }

    public void testNonModularIndexRefreshed() throws Exception {
        setUp(false);
        initialIndex();
        assertIndexMethod("initial index must contain oldMethod", "oldMethod", "newMethod");

        TestUtilities.copyStringToFile(mainJava, MAIN_NEW);

        reindex();
        assertIndexMethod("reindex after rename must refresh the index", "newMethod", "oldMethod");
    }

    private void setUp(boolean modular) throws Exception {
        this.modular = modular;
        SourceUtilsTestUtil.prepareTest(new String[0], binQuery);

        clearWorkDir();
        File wdFile = getWorkDir();
        FileUtil.refreshFor(wdFile);
        FileObject wd = FileUtil.toFileObject(wdFile);
        src = FileUtil.createFolder(wd, "mainSrc");
        FileObject target = FileUtil.createFolder(wd, "target");
        buildRoot = FileUtil.createFolder(target, "classes");
        cache = FileUtil.createFolder(wd, "cache");
        binQuery.source = src.toURL();
        binQuery.binary = buildRoot.toURL();

        // classpaths as the maven plugin provides them for the main source group:
        // the output directory is on the compile path and, for a modular project,
        // also on the module compile path;
        FileObject[] cpElems = {buildRoot};
        FileObject[] mpElems = modular ? new FileObject[] {buildRoot} : new FileObject[0];
        SourceUtilsTestUtil.prepareTest(src, buildRoot, cache, cpElems, mpElems);
        SourceUtilsTestUtil.setSourceLevel(src, "21");

        if (modular) {
            TestUtilities.copyStringToFile(FileUtil.createData(src, "module-info.java"), MODULE_INFO);
        }
        mainJava = FileUtil.createData(src, "demo/Main.java");
        TestUtilities.copyStringToFile(mainJava, MAIN_OLD);

        // the output directory is in sync with the sources (a previous build)
        compileMain();
        FileUtil.refreshFor(wdFile);
    }

    private void compileMain() throws Exception {
        File srcDir = FileUtil.toFile(src);
        List<String> args = new ArrayList<>();
        args.add("-d");
        args.add(FileUtil.toFile(buildRoot).getPath());
        if (modular) {
            args.add(new File(srcDir, "module-info.java").getPath());
        }
        args.add(new File(srcDir, "demo/Main.java").getPath());
        int rc = ToolProvider.getSystemJavaCompiler().run(System.in, System.out, System.err, args.toArray(String[]::new));
        assertEquals("javac must succeed", 0, rc);
    }

    /** Indexes the root for the first time (registers it with the index infrastructure). */
    private void initialIndex() throws Exception {
        IndexingManager.getDefault().refreshIndexAndWait(src.toURL(), null);
    }

    /** Incremental reindex of the modified files, as the IDE does after an editor change. */
    private void reindex() {
        // wait=true: blocks until the indexing job is finished
        IndexingManager.getDefault().refreshAllIndices(false, true, src);
    }

    private void assertIndexMethod(String msg, String expected, String unexpected) throws Exception {
        File classFolder = JavaIndex.getClassFolder(src.toURL());
        StringBuilder listing = new StringBuilder();
        list(classFolder, listing);
        File sig = new File(classFolder, "demo/Main.sig");
        assertTrue(msg + " - demo/Main.sig not found in " + classFolder + ":\n" + listing, sig.isFile());
        // the .sig file is a raw class file, so search it byte-wise
        byte[] content = Files.readAllBytes(sig.toPath());
        assertTrue(msg + " - index must contain " + expected, containsAscii(content, expected));
        assertFalse(msg + " - index must not contain " + unexpected, containsAscii(content, unexpected));
        assertFalse(msg + " - no errors expected after indexing", ErrorsCache.isInError(src, true));
    }

    private static boolean containsAscii(byte[] haystack, String needle) {
        byte[] n = needle.getBytes(StandardCharsets.US_ASCII);
        outer:
        for (int i = 0; i + n.length <= haystack.length; i++) {
            for (int j = 0; j < n.length; j++) {
                if (haystack[i + j] != n[j]) {
                    continue outer;
                }
            }
            return true;
        }
        return false;
    }

    private static void list(File dir, StringBuilder sb) {
        if (dir.isDirectory()) {
            File[] ch = dir.listFiles();
            if (ch != null) {
                for (File f : ch) {
                    sb.append(dir.getName()).append('/').append(f.getName()).append(' ');
                    list(f, sb);
                }
            }
        }
    }

    /**
     * The whole point of the issue: a (test) file whose module path contains the
     * main output directory must resolve the main classes from the (fresh) index
     * class folder, not from the raw, stale output directory.
     */
    private void assertResolutionNotStale() throws Exception {
        ClassPath boot = JavaPlatformManager.getDefault().getDefaultPlatform().getBootstrapLibraries();
        ClassPath cp = ClassPathSupport.createClassPath(buildRoot.toURL());
        ClasspathInfo cpi = new ClasspathInfo.Builder(boot)
                .setModuleCompilePath(cp)
                .setModuleClassPath(cp)
                .setClassPath(cp)
                .build();
        JavaFileManager fm = ClasspathInfoAccessor.getINSTANCE().createFileManager(cpi, "21");
        JavaFileObject main = null;
        for (java.util.Set<? extends JavaFileManager.Location> set : fm.listLocationsForModules(StandardLocation.MODULE_PATH)) {
            for (JavaFileManager.Location l : set) {
                if ("m.test".equals(fm.inferModuleName(l))) {
                    main = fm.getJavaFileForInput(l, "demo.Main", JavaFileObject.Kind.CLASS);
                }
            }
        }
        assertNotNull("demo.Main must be resolvable via the module path", main);
        System.out.println("  [modular-refresh] demo.Main resolved to: " + main.toUri());
        assertFalse("demo.Main must not be resolved from the raw (stale) output directory: " + main.toUri(),
                main.toUri().toString().contains(FileUtil.toFile(buildRoot).getPath()));
    }
}
