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

import java.io.File;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import javax.swing.event.ChangeListener;
import javax.tools.JavaFileManager;
import javax.tools.JavaFileObject;
import javax.tools.StandardLocation;
import javax.tools.ToolProvider;
import org.netbeans.ProxyURLStreamHandlerFactory;
import org.netbeans.api.java.classpath.ClassPath;
import org.netbeans.api.java.platform.JavaPlatformManager;
import org.netbeans.api.java.queries.BinaryForSourceQuery;
import org.netbeans.api.java.queries.SourceForBinaryQuery;
import org.netbeans.api.java.source.ClasspathInfo;
import org.netbeans.junit.MockServices;
import org.netbeans.modules.java.source.ClassIndexTestCase;
import org.netbeans.modules.java.source.indexing.JavaIndex;
import org.netbeans.modules.java.source.usages.ClassIndexImpl;
import org.netbeans.modules.java.source.usages.ClassIndexManager;
import org.netbeans.modules.java.source.usages.ClasspathInfoAccessor;
import org.netbeans.modules.parsing.impl.indexing.CacheFolder;
import org.netbeans.spi.java.classpath.support.ClassPathSupport;
import org.netbeans.spi.java.queries.BinaryForSourceQueryImplementation;
import org.netbeans.spi.java.queries.SourceForBinaryQueryImplementation2;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;
import org.openide.filesystems.URLMapper;
import org.openide.util.ChangeSupport;
import org.openide.util.Lookup;
import org.openide.util.Pair;

/**
 * Test for https://github.com/apache/netbeans/issues/6725 :
 * a test source file of a modular project must resolve classes of the main
 * source group from the index class folder, not from the raw stale
 * {@code target/classes} binary root.
 */
public class ModulePathRefreshTest extends ClassIndexTestCase {

    public ModulePathRefreshTest(String name) {
        super(name);
    }

    /** Maps the main source root to the main binary root in both directions. */
    public static final class BinAndSrc implements BinaryForSourceQueryImplementation, SourceForBinaryQueryImplementation2 {
        private volatile Pair<URL, URL> root;

        public static BinAndSrc getInstance() {
            return Lookup.getDefault().lookup(BinAndSrc.class);
        }

        void register(URL srcRoot, URL binRoot) {
            this.root = Pair.of(srcRoot, binRoot);
        }

        @Override
        public BinaryForSourceQuery.Result findBinaryRoots(URL sourceRoot) {
            Pair<URL, URL> cur = root;
            if (cur != null && cur.first().equals(sourceRoot)) {
                return new BinaryForSourceQuery.Result() {
                    @Override
                    public URL[] getRoots() {
                        return new URL[] {cur.second()};
                    }
                    @Override
                    public void addChangeListener(ChangeListener l) {
                    }
                    @Override
                    public void removeChangeListener(ChangeListener l) {
                    }
                };
            }
            return null;
        }

        @Override
        public SourceForBinaryQueryImplementation2.Result findSourceRoots2(URL binaryRoot) {
            Pair<URL, URL> cur = root;
            if (cur != null && cur.second().equals(binaryRoot)) {
                FileObject srcFo = URLMapper.findFileObject(cur.first());
                if (srcFo == null) {
                    return null;
                }
                return new Result() {
                    private final ChangeSupport cs = new ChangeSupport(this);
                    @Override
                    public FileObject[] getRoots() {
                        return new FileObject[] {srcFo};
                    }
                    @Override
                    public boolean preferSources() {
                        return true;
                    }
                    @Override
                    public void addChangeListener(ChangeListener l) {
                        cs.addChangeListener(l);
                    }
                    @Override
                    public void removeChangeListener(ChangeListener l) {
                        cs.removeChangeListener(l);
                    }
                };
            }
            return null;
        }

        @Override
        public SourceForBinaryQuery.Result findSourceRoots(URL binaryRoot) {
            return findSourceRoots2(binaryRoot);
        }
    }

    private static final String MODULE_INFO = "module m.test { requires java.base; }\n";
    private static final String MAIN_NEW = "package demo;\npublic class Main {\n    public static void newMethod() {}\n}\n";
    private static final String MAIN_OLD = "package demo;\npublic class Main {\n    public static void oldMethod() {}\n}\n";
    private static final String TEST_SRC = "package demo;\npublic class MainTest {\n    public static void t() {\n        Main.newMethod();\n    }\n}\n";

    private File wd;
    private File mainSrc;
    private File mainBin;
    private File testSrc;
    private URL mainSrcUrl;
    private URL mainBinUrl;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        clearWorkDir();
        ProxyURLStreamHandlerFactory.register();
        MockServices.setServices(BinAndSrc.class);
        wd = getWorkDir();
        File cache = new File(wd, "cache");
        cache.mkdirs();
        CacheFolder.setCacheFolder(FileUtil.toFileObject(cache));

        // main source root (module m.test); current source has newMethod
        mainSrc = new File(wd, "mainSrc");
        write(mainSrc, "module-info.java", MODULE_INFO);
        write(mainSrc, "demo/Main.java", MAIN_NEW);

        // main binary root (target/classes): stale, compiled from oldMethod
        mainBin = new File(wd, "mainBin");
        File oldGen = new File(wd, "oldGen");
        write(oldGen, "module-info.java", MODULE_INFO);
        write(oldGen, "demo/Main.java", MAIN_OLD);
        compile(oldGen, mainBin);

        // test source root calling newMethod
        testSrc = new File(wd, "testSrc");
        write(testSrc, "demo/MainTest.java", TEST_SRC);

        FileUtil.refreshFor(wd);
        mainSrcUrl = FileUtil.urlForArchiveOrDir(mainSrc);
        mainBinUrl = FileUtil.urlForArchiveOrDir(mainBin);
        BinAndSrc.getInstance().register(mainSrcUrl, mainBinUrl);

        // index the main source root as the IDE's background indexer would
        beginTx();
        ClassIndexImpl qi = ClassIndexManager.getDefault().createUsagesQuery(mainSrcUrl, true);
        qi.setState(ClassIndexImpl.State.INITIALIZED);
        JavaIndex.setAttribute(mainSrcUrl, ClassIndexManager.PROP_SOURCE_ROOT, "true");
        JavaIndex.setAttribute(mainSrcUrl, JavaIndex.ATTR_MODULE_NAME, "m.test");
        commitTx();
    }

    private static void write(File root, String relPath, String content) throws Exception {
        File f = new File(root, relPath);
        f.getParentFile().mkdirs();
        Files.write(f.toPath(), content.getBytes(StandardCharsets.UTF_8));
    }

    private void compile(File srcRoot, File outDir) throws Exception {
        List<String> args = new ArrayList<>();
        args.add("-d");
        args.add(outDir.getPath());
        args.add(new File(srcRoot, "module-info.java").getPath());
        args.add(new File(srcRoot, "demo/Main.java").getPath());
        int rc = ToolProvider.getSystemJavaCompiler().run(System.in, System.out, System.err, args.toArray(String[]::new));
        assertEquals("javac must succeed", 0, rc);
    }

    /** Puts the classes from classesDir into the index class folder of the main source root. */
    private void indexClassesFrom(File classesDir) throws Exception {
        File idxClasses = JavaIndex.getClassFolder(mainSrcUrl);
        idxClasses.mkdirs();
        copyRec(classesDir, idxClasses);
    }

    private void copyRec(File from, File to) throws Exception {
        if (from.isDirectory()) {
            to.mkdirs();
            for (File c : from.listFiles()) {
                copyRec(c, new File(to, c.getName()));
            }
        } else {
            to.getParentFile().mkdirs();
            Files.copy(from.toPath(), to.toPath(), StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private ClassPath mainBinClassPath() {
        return ClassPathSupport.createClassPath(mainBinUrl);
    }

    private ClassPath sourcePath() {
        return ClassPathSupport.createClassPath(FileUtil.urlForArchiveOrDir(testSrc));
    }

    private org.netbeans.api.java.source.ClasspathInfo testFileCpInfo(boolean modular) {
        ClassPath boot = JavaPlatformManager.getDefault().getDefaultPlatform().getBootstrapLibraries();
        ClassPath mainBin = modular ? mainBinClassPath() : ClassPath.EMPTY;
        return new ClasspathInfo.Builder(boot)
                .setModuleCompilePath(mainBin)
                .setModuleClassPath(mainBin)
                .setClassPath(mainBinClassPath())
                .setSourcePath(sourcePath())
                .build();
    }

    private String moduleRootForMain(org.netbeans.api.java.source.ClasspathInfo cpi) throws Exception {
        JavaFileManager fm = ClasspathInfoAccessor.getINSTANCE().createFileManager(cpi, "21");
        JavaFileObject main = null;
        for (Set<? extends JavaFileManager.Location> set : fm.listLocationsForModules(StandardLocation.MODULE_PATH)) {
            for (JavaFileManager.Location l : set) {
                if ("m.test".equals(fm.inferModuleName(l))) {
                    main = fm.getJavaFileForInput(l, "demo.Main", JavaFileObject.Kind.CLASS);
                }
            }
        }
        return main != null ? main.toUri().toString() : null;
    }

    private boolean isStale(String uri) {
        return uri != null && uri.contains("mainBin");
    }

    public void testModularFreshIndex() throws Exception {
        // index class folder contains FRESH classes (compiled from the current sources)
        File gen = new File(wd, "freshGen");
        write(gen, "module-info.java", MODULE_INFO);
        write(gen, "demo/Main.java", MAIN_NEW);
        File out = new File(wd, "freshOut");
        compile(gen, out);
        indexClassesFrom(out);

        String uri = moduleRootForMain(testFileCpInfo(true));
        assertNotNull("demo.Main must be resolvable in modular mode", uri);
        assertFalse("modular test file must not resolve demo.Main from the raw stale binary root", isStale(uri));
    }

    public void testModularStaleIndex() throws Exception {
        // index class folder contains the STALE classes (copy of the stale binary)
        indexClassesFrom(mainBin);

        String uri = moduleRootForMain(testFileCpInfo(true));
        // even with a stale index, classes must not be read from the raw binary root
        assertNotNull("demo.Main must be resolvable in modular mode", uri);
        assertFalse("modular test file must not resolve demo.Main from the raw stale binary root", isStale(uri));
    }

    public void testNonModularControl() throws Exception {
        indexClassesFrom(mainBin);
        org.netbeans.api.java.source.ClasspathInfo cpi = testFileCpInfo(false);
        JavaFileManager fm = ClasspathInfoAccessor.getINSTANCE().createFileManager(cpi, "21");
        JavaFileObject main = fm.getJavaFileForInput(StandardLocation.CLASS_PATH, "demo.Main", JavaFileObject.Kind.CLASS);
        assertNotNull("demo.Main must be resolvable in non-modular mode", main);
        assertFalse("non-modular test file must not resolve demo.Main from the raw stale binary root",
                isStale(main.toUri().toString()));
    }
}
