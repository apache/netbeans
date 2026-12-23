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
 * Diagnostic test for https://github.com/apache/netbeans/issues/6725 :
 * a test source file of a modular Maven project must not resolve classes of the
 * main source group from a stale binary (target/classes).
 *
 * <p>The test mimics the classpath configuration the maven plugin provides for a
 * test source file of a project that has a main module-info but no test
 * module-info:</p>
 * <ul>
 *   <li>MODULE_COMPILE_PATH: [target/classes] (the main module as a binary dir)</li>
 *   <li>MODULE_CLASS_PATH:   [target/classes, target/test-classes, test deps]</li>
 *   <li>COMPILE:             [target/classes]</li>
 *   <li>SOURCE:              [test source root]</li>
 * </ul>
 *
 * <p>and checks from which root the parser's file manager loads the main class:
 * the raw (stale) binary root or the per-source-root index class folder (kept in
 * sync with the sources by the indexer).</p>
 *
 * @author mbien
 */
public class ModulePathRefreshTest extends ClassIndexTestCase {

    public ModulePathRefreshTest(String name) {
        super(name);
    }

    /** SFBQ + BFSQ that maps the main binary root to the main source root. */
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
            final Pair<URL, URL> cur = root;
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
            final Pair<URL, URL> cur = root;
            if (cur != null && cur.second().equals(binaryRoot)) {
                final URL src = cur.first();
                final FileObject srcFo = URLMapper.findFileObject(src);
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
        File cache = new File(wd, "cache");    //NOI18N
        cache.mkdirs();
        CacheFolder.setCacheFolder(FileUtil.toFileObject(cache));

        // main source root (module m.test); current source has newMethod
        mainSrc = new File(wd, "mainSrc");
        write(mainSrc, "module-info.java", MODULE_INFO);
        write(mainSrc, "demo/Main.java", MAIN_NEW);

        // main binary root (target/classes); STALE: compiled from oldMethod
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

        // the main source root is indexed (a source usages query exists and is initialized),
        // as the IDE's background indexer would have done; the indexer also records
        // the source-root and module-name attributes.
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
        java.nio.file.Files.write(f.toPath(), content.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    private void compile(File srcRoot, File outDir) throws Exception {
        List<String> args = new ArrayList<>();
        args.add("-d");
        args.add(outDir.getPath());
        args.add(new File(srcRoot, "module-info.java").getPath());
        args.add(new File(srcRoot, "demo/Main.java").getPath());
        ToolProvider.getSystemJavaCompiler().run(System.in, System.out, System.err, args.toArray(String[]::new));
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
            java.nio.file.Files.copy(from.toPath(), to.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private ClassPath modCompilePath() {
        return ClassPathSupport.createClassPath(mainBinUrl);
    }

    private ClassPath modClassPath() {
        return ClassPathSupport.createClassPath(mainBinUrl);
    }

    private ClassPath compilePath() {
        return ClassPathSupport.createClassPath(mainBinUrl);
    }

    private ClassPath sourcePath() {
        return ClassPathSupport.createClassPath(FileUtil.urlForArchiveOrDir(testSrc));
    }

    private org.netbeans.api.java.source.ClasspathInfo testFileCpInfo(boolean modular) {
        ClassPath boot = JavaPlatformManager.getDefault().getDefaultPlatform().getBootstrapLibraries();
        ClassPath modCompile = modular ? modCompilePath() : ClassPath.EMPTY;
        ClassPath modClass = modular ? modClassPath() : ClassPath.EMPTY;
        return new org.netbeans.api.java.source.ClasspathInfo.Builder(boot)
                .setModuleCompilePath(modCompile)
                .setModuleClassPath(modClass)
                .setClassPath(compilePath())
                .setSourcePath(sourcePath())
                .build();
    }

    private String moduleRootForMain(org.netbeans.api.java.source.ClasspathInfo cpi) throws Exception {
        JavaFileManager fm = ClasspathInfoAccessor.getINSTANCE().createFileManager(cpi, "21");
        JavaFileObject main = null;
        for (Set<? extends JavaFileManager.Location> set : fm.listLocationsForModules(StandardLocation.MODULE_PATH)) {
            for (JavaFileManager.Location l : set) {
                String mn = fm.inferModuleName(l);
                System.out.println("  [test] module location: " + l + " name: " + mn);
                if ("m.test".equals(mn)) {
                    main = fm.getJavaFileForInput(l, "demo.Main", JavaFileObject.Kind.CLASS);
                }
            }
        }
        if (main != null) {
            System.out.println("  [test] demo.Main resolved to: " + main.toUri());
            return main.toUri().toString();
        }
        System.out.println("  [test] demo.Main NOT resolved via MODULE_PATH");
        return null;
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
        System.out.println("  [stale-index] demo.Main resolved to: " + uri);
        // This documents current behaviour: even with a (stale) index the class must not
        // be read from the raw binary root.
        assertNotNull("demo.Main must be resolvable in modular mode", uri);
        assertFalse("modular test file must not resolve demo.Main from the raw stale binary root", isStale(uri));
    }

    public void testNonModularControl() throws Exception {
        indexClassesFrom(mainBin);
        org.netbeans.api.java.source.ClasspathInfo cpi = testFileCpInfo(false);
        JavaFileManager fm = ClasspathInfoAccessor.getINSTANCE().createFileManager(cpi, "21");
        JavaFileObject main = fm.getJavaFileForInput(StandardLocation.CLASS_PATH, "demo.Main", JavaFileObject.Kind.CLASS);
        if (main != null) {
            System.out.println("  [non-modular] demo.Main resolved to: " + main.toUri());
            assertFalse("non-modular test file must not resolve demo.Main from the raw stale binary root",
                    isStale(main.toUri().toString()));
        } else {
            System.out.println("  [non-modular] demo.Main NOT resolved via CLASS_PATH");
        }
    }
}
