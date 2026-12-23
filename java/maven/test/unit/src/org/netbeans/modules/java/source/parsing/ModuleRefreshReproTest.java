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
import java.beans.PropertyChangeListener;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import javax.tools.Diagnostic;
import javax.tools.JavaFileObject;
import javax.tools.ToolProvider;
import org.netbeans.api.java.platform.JavaPlatform;
import org.netbeans.api.java.project.JavaProjectConstants;
import org.netbeans.api.java.source.ClasspathInfo;
import org.netbeans.api.java.source.TestUtilities;
import org.netbeans.api.project.FileOwnerQuery;
import org.netbeans.api.project.Project;
import org.netbeans.api.project.Sources;
import org.netbeans.junit.NbTestCase;
import org.netbeans.modules.java.api.common.TestJavaPlatform;
import org.netbeans.modules.java.platform.implspi.JavaPlatformProvider;
import org.netbeans.modules.java.source.indexing.JavaIndex;
import org.netbeans.modules.parsing.api.indexing.IndexingManager;
import org.netbeans.modules.parsing.spi.indexing.ErrorsCache;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;
import org.openide.filesystems.test.TestFileUtils;
import org.openide.util.test.MockLookup;

/**
 * Test for https://github.com/apache/netbeans/issues/6725 :
 * a maven project with a {@code module-info.java} in the main source root
 * (and none in the test source root). After a method is renamed in the main
 * class, the saved test file must not show "cannot find symbol" - the main
 * class must be resolved from the refreshed index, not from the stale
 * {@code target/classes}.
 *
 * <p>The test uses the real maven classpath provider, the real indexer and
 * the real (foreground, i.e. editor-like) {@link JavacParser} for the test
 * file. It is placed in the {@code org.netbeans.modules.java.source.parsing}
 * package in order to use the same task creation path as the editor.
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

    private FileObject srcMain;
    private FileObject srcTest;
    private FileObject mainFile;
    private FileObject testFile;
    private FileObject targetClasses;
    private boolean modular;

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
        // Do not wipe the index cache folder: the DefaultCacheFolderProvider
        // singleton keeps its root-to-segment mapping in memory. The work dir
        // (and hence the root URLs and their index folders) is unique per run.
        FileObject d = FileUtil.toFileObject(getWorkDir());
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
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int rc = ToolProvider.getSystemJavaCompiler().run(
                System.in, out, out, args.toArray(String[]::new));
        String javacOut = out.toString(StandardCharsets.UTF_8);
        assertEquals("javac must succeed:\n" + javacOut, 0, rc);
    }

    private void doRepro() throws Exception {
        String mode = modular ? "MODULAR" : "NON-MODULAR";

        // 1. make sure both roots are indexed (explicit full rescan; the
        //    FSL-driven auto-reindex is flaky in headless unit tests)
        IndexingManager.getDefault().refreshIndexAndWait(srcMain.toURL(), null, true);
        IndexingManager.getDefault().refreshIndexAndWait(srcTest.toURL(), null, true);

        assertIndex("initial index", srcMain, "bugs/refresh/RefreshBug.sig", "oldMethod", "newMethod");
        assertFalse("initial index: indexing is in error", ErrorsCache.isInError(srcMain, true));

        // the single ClasspathInfo the editor caches for the test file
        ClasspathInfo cpInfo = ClasspathInfo.create(testFile);

        // 2. baseline parse before the rename: clean
        List<String> baselineErrors = parseTestFile(cpInfo);
        assertTrue("baseline parse must be clean: " + baselineErrors, baselineErrors.isEmpty());

        // 3. the rename refactoring renames oldMethod to newMethod in main and test
        Files.write(FileUtil.toFile(mainFile).toPath(), MAIN_NEW.getBytes(StandardCharsets.UTF_8));
        Files.write(FileUtil.toFile(testFile).toPath(), TEST_NEW.getBytes(StandardCharsets.UTF_8));
        FileUtil.refreshFor(FileUtil.toFile(mainFile), FileUtil.toFile(testFile));

        // 4. the editor re-parses the test file right away while the index is
        //    still stale
        parseTestFile(cpInfo);

        // 5. the IDE incrementally reindexes the modified files (FSL driven
        //    in the real IDE; explicit full rescan here for determinism)
        IndexingManager.getDefault().refreshAllIndices(false, true,
                FileUtil.toFile(mainFile), FileUtil.toFile(testFile));
        assertIndex(mode + ": main index must be refreshed after reindex", srcMain, "bugs/refresh/RefreshBug.sig", "newMethod", "oldMethod");
        // the test root itself must have been indexed as well: if it is not
        // (e.g. because a classpath is flagged INCOMPLETE and the root is
        // skipped by the indexer), the editor is never re-validated
        assertIndex(mode + ": test index must be refreshed after reindex", srcTest, "bugs/refresh/RefreshBugTest.sig", "newMethod", "oldMethod");

        // 6. the editor re-parses the test file again: no "cannot find symbol"
        List<String> errorsAfterReindex = parseTestFile(cpInfo);
        assertTrue(mode + ": parse after reindex must be clean: " + errorsAfterReindex,
                errorsAfterReindex.isEmpty());
    }

    private void assertIndex(String message, FileObject root, String sigPath,
            String expected, String unexpected) throws Exception {
        File classFolder = JavaIndex.getClassFolder(root.toURL());
        assertNotNull(message + ": index class folder of " + root + " not found", classFolder);
        File sig = new File(classFolder, sigPath);
        assertTrue(message + ": " + sig + " not found", sig.isFile());
        String content = new String(Files.readAllBytes(sig.toPath()), StandardCharsets.UTF_8);
        assertTrue(message + ": index must contain " + expected, content.contains(expected));
        assertFalse(message + ": index must not contain " + unexpected, content.contains(unexpected));
    }

    /**
     * @return the error diagnostics of the parse
     */
    private List<String> parseTestFile(ClasspathInfo cpInfo) throws Exception {
        JavaFileObject testJfo = FileObjects.sourceFileObject(testFile, srcTest);
        List<Diagnostic<? extends JavaFileObject>> diags = new ArrayList<>();
        JavacTaskImpl jt = JavacParser.createJavacTask(testFile, List.of(testJfo), srcTest, cpInfo, null, diags::add, false);
        jt.parse();
        jt.enter();
        jt.analyze();

        List<String> errors = new ArrayList<>();
        for (Diagnostic<? extends JavaFileObject> diag : diags) {
            if (diag.getKind() == Diagnostic.Kind.ERROR) {
                errors.add(diag.getLineNumber() + ": " + diag.getMessage(null));
            }
        }
        return errors;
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
