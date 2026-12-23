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

import com.sun.tools.javac.api.JavacTool;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import javax.swing.event.ChangeListener;
import javax.tools.ForwardingJavaFileManager;
import javax.tools.JavaFileManager;
import javax.tools.JavaFileManager.Location;
import javax.tools.JavaFileObject;
import javax.tools.JavaFileObject.Kind;
import javax.tools.SimpleJavaFileObject;
import javax.tools.ToolProvider;
import static junit.framework.TestCase.assertEquals;
import org.netbeans.api.java.queries.BinaryForSourceQuery;
import org.netbeans.api.java.source.ClasspathInfo;
import org.netbeans.api.java.source.CompilationController;
import org.netbeans.api.java.source.JavaSource;
import org.netbeans.api.java.source.JavaSource.Phase;
import org.netbeans.api.java.source.SourceUtilsTestUtil;
import org.netbeans.api.java.source.Task;
import org.netbeans.api.java.source.TestUtilities;
import org.netbeans.junit.NbTestCase;
import org.netbeans.modules.java.source.tasklist.CompilerSettings;
import org.netbeans.modules.java.source.usages.ClasspathInfoAccessor;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;
import org.netbeans.spi.java.queries.BinaryForSourceQueryImplementation;

public class PatchModuleTest extends NbTestCase {

    public PatchModuleTest(String name) {
        super(name);
    }

    private FileObject sourceRoot;
    private FileObject classRoot;
    private FileObject cp;

    @Override
    protected void setUp() throws Exception {
        SourceUtilsTestUtil.prepareTest(new String[0], new Object[] {settings, binaryForSource});
        clearWorkDir();
        prepareTest();
    }

    public void testNETBEANS_4044() throws Exception {
        settings.commandLine = "-Xnb-Xmodule:patch";
        binaryForSource.result = new BinaryForSourceQuery.Result() {
            @Override
            public URL[] getRoots() {
                return new URL[] {classRoot.toURL()};
            }
            @Override
            public void addChangeListener(ChangeListener l) {}
            @Override
            public void removeChangeListener(ChangeListener l) {}
        };
        FileObject sourceModule = createFile("module-info.java", "module patch {}"); SourceUtilsTestUtil.setSourceLevel(sourceModule, "11");
        FileObject source1 = createFile("patch/Patch.java", "package patch; class Patch { Dep dep; }"); SourceUtilsTestUtil.setSourceLevel(source1, "11");
        FileObject source2 = createFile("patch/Dep.java", "package patch; class Dep { }"); SourceUtilsTestUtil.setSourceLevel(source2, "11");
        ClasspathInfo cpInfo = ClasspathInfo.create(sourceModule);
        try (JavaFileManager fm = ClasspathInfoAccessor.getINSTANCE().createFileManager(cpInfo, "11");
             JavaFileManager output = new OutputFileManager(fm)) {
            List<JavaFileObject> files = new ArrayList<>();
            Enumeration<? extends FileObject> en = sourceRoot.getChildren(true);
            while (en.hasMoreElements()) {
                FileObject f = en.nextElement();
                if (f.isData()) {
                    files.add(FileObjects.fileObjectFileObject(f, sourceRoot, null, null));
                }
            }
            assertTrue(JavacTool.create().getTask(null, output, null, null, null, files).call());
        }
        JavaSource js = JavaSource.forFileObject(source1);

        js.runUserActionTask(new Task<CompilationController>() {
            public void run(CompilationController parameter) throws Exception {
                assertTrue(Phase.RESOLVED.compareTo(parameter.toPhase(Phase.RESOLVED)) <= 0);
                assertEquals(parameter.getDiagnostics().toString(), 0, parameter.getDiagnostics().size());
            }
        }, true);
    }

    /**
     * https://github.com/apache/netbeans/issues/6725 :
     * an archive that reports itself as a binary root of the source root
     * (the project's own artifact in the local maven repository, as
     * reported by the maven BinaryForSourceQuery) must not be added as a
     * binary root of the patched module: the stale class it contains must
     * not shadow the fresh class of the module path output directory.
     */
    public void testStaleArchiveBinaryDoesNotShadowFreshModule() throws Exception {
        FileObject workFO = FileUtil.toFileObject(getWorkDir());

        // the main module, fresh, as compiled by the IDE build:
        // Main with the renamed method
        FileObject freshSrc = workFO.createFolder("main");
        FileObject freshModuleInfo = createFile(freshSrc, "module-info.java", "module patch {}");
        FileObject freshMain = createFile(freshSrc, "patch/Main.java",
                "package patch;\nclass Main { static void newMethod() {} }");
        File freshOut = new File(getWorkDir(), "fresh-classes");
        assertTrue(freshOut.mkdirs());
        compileTo(freshOut, freshModuleInfo, freshMain);

        // the main module in its pre-rename state, as shipped in the
        // project's own stale archive:
        FileObject staleSrc = workFO.createFolder("main-stale");
        FileObject staleModuleInfo = createFile(staleSrc, "module-info.java", "module patch {}");
        FileObject staleMain = createFile(staleSrc, "patch/Main.java",
                "package patch;\nclass Main { static void oldMethod() {} }");
        File staleOut = new File(getWorkDir(), "stale-classes");
        assertTrue(staleOut.mkdirs());
        compileTo(staleOut, staleModuleInfo, staleMain);
        File staleJar = createJar(staleOut, new File(getWorkDir(), "stale-classes.jar"));

        // the test output directory: does not contain Main
        File testClasses = new File(getWorkDir(), "test-classes");
        assertTrue(testClasses.mkdirs());

        // the source root being parsed: the test file, no module-info
        // (the module is provided by -Xnb-Xmodule), no Main.java
        FileObject use = createFile("patch/Use.java",
                "package patch;\nclass Use { void go() { Main.newMethod(); } }");
        SourceUtilsTestUtil.setSourceLevel(use, "11");

        // the module path contains only the fresh main output
        SourceUtilsTestUtil.prepareTest(
                sourceRoot, workFO.getFileObject("build"), workFO.getFileObject("cache"),
                new FileObject[0],
                new FileObject[] {FileUtil.toFileObject(freshOut)});

        settings.commandLine = "-Xnb-Xmodule:patch";
        binaryForSource.result = new BinaryForSourceQuery.Result() {
            @Override
            public URL[] getRoots() {
                return new URL[] {
                    FileUtil.urlForArchiveOrDir(testClasses),
                    FileUtil.urlForArchiveOrDir(staleJar),
                };
            }
            @Override
            public void addChangeListener(ChangeListener l) {}
            @Override
            public void removeChangeListener(ChangeListener l) {}
        };

        // the editor-like parse of the test file: Main must be resolved from
        // the fresh module output, not from the stale archive
        JavaSource js = JavaSource.forFileObject(use);

        js.runUserActionTask(new Task<CompilationController>() {
            public void run(CompilationController parameter) throws Exception {
                assertTrue(Phase.RESOLVED.compareTo(parameter.toPhase(Phase.RESOLVED)) <= 0);
                assertEquals(parameter.getDiagnostics().toString(), 0, parameter.getDiagnostics().size());
            }
        }, true);
    }

    public void testArchiveOnlyBinaryRootIsUsedAsFallback() throws Exception {
        FileObject workFO = FileUtil.toFileObject(getWorkDir());

        // the main module, fresh, as compiled by the IDE build
        FileObject freshSrc = workFO.createFolder("fallback-main");
        FileObject freshModuleInfo = createFile(freshSrc, "module-info.java", "module patch {}");
        File freshOut = new File(getWorkDir(), "fallback-classes");
        assertTrue(freshOut.mkdirs());
        compileTo(freshOut, freshModuleInfo);

        // a class available only through the archive reported as binary root
        FileObject archivedSrc = workFO.createFolder("fallback-archived");
        FileObject archivedClass = createFile(archivedSrc, "patch/Archived.java", "package patch;\nclass Archived {}");
        File archivedOut = new File(getWorkDir(), "fallback-archived-classes");
        assertTrue(archivedOut.mkdirs());
        compileTo(archivedOut, archivedClass);
        File archivedJar = createJar(archivedOut, new File(getWorkDir(), "fallback-archived.jar"));

        FileObject use = createFile("patch/FallbackUse.java", "package patch;\nclass FallbackUse { Archived archived; }");
        SourceUtilsTestUtil.setSourceLevel(use, "11");

        SourceUtilsTestUtil.prepareTest(
                sourceRoot, workFO.getFileObject("build"), workFO.getFileObject("cache"),
                new FileObject[0],
                new FileObject[] {FileUtil.toFileObject(freshOut)}
        );

        settings.commandLine = "-Xnb-Xmodule:patch";
        binaryForSource.result = new BinaryForSourceQuery.Result() {
            @Override
            public URL[] getRoots() {
                return new URL[] {FileUtil.urlForArchiveOrDir(archivedJar)};
            }
            @Override
            public void addChangeListener(ChangeListener l) {}
            @Override
            public void removeChangeListener(ChangeListener l) {}
        };

        JavaSource js = JavaSource.forFileObject(use);

        js.runUserActionTask((CompilationController parameter) -> {
            assertTrue(Phase.RESOLVED.compareTo(parameter.toPhase(Phase.RESOLVED)) <= 0);
            assertEquals(parameter.getDiagnostics().toString(), 0, parameter.getDiagnostics().size());
        }, true);
    }

    @Override
    protected void tearDown() throws Exception {
        super.tearDown();
        settings.commandLine = null;
        binaryForSource.result = null;
    }

    private FileObject createFile(String path, String content) throws Exception {
        return createFile(sourceRoot, path, content);
    }

    private FileObject createFile(FileObject parent, String path, String content) throws Exception {
        FileObject file = FileUtil.createData(parent, path);
        TestUtilities.copyStringToFile(file, content);

        return file;
    }

    private static void compileTo(File outDir, FileObject... sources) throws Exception {
        List<String> args = new ArrayList<>();
        args.add("-d");
        args.add(outDir.getPath());
        for (FileObject f : sources) {
            args.add(FileUtil.toFile(f).getPath());
        }
        int rc = ToolProvider.getSystemJavaCompiler().run(
                System.in, System.out, System.err, args.toArray(new String[0]));
        assertEquals("javac must succeed", 0, rc);
    }

    private static File createJar(File inDir, File jarFile) throws IOException {
        try (JarOutputStream jos = new JarOutputStream(new FileOutputStream(jarFile))) {
            addJarEntries(jos, inDir, inDir);
        }
        return jarFile;
    }

    private static void addJarEntries(JarOutputStream jos, File dir, File base) throws IOException {
        File[] children = dir.listFiles();
        if (children != null) {
            for (File c : children) {
                if (c.isDirectory()) {
                    addJarEntries(jos, c, base);
                } else {
                    String name = base.toPath().relativize(c.toPath())
                            .toString().replace(File.separatorChar, '/');
                    jos.putNextEntry(new JarEntry(name));
                    Files.copy(c.toPath(), jos);
                    jos.closeEntry();
                }
            }
        }
    }

    private void prepareTest() throws Exception {
        File work = getWorkDir();
        FileObject workFO = FileUtil.toFileObject(work);

        assertNotNull(workFO);

        sourceRoot = workFO.createFolder("src");
        classRoot = workFO.createFolder("class");

        FileObject buildRoot  = workFO.createFolder("build");
        FileObject cache = workFO.createFolder("cache");

        SourceUtilsTestUtil.prepareTest(sourceRoot, buildRoot, cache, new FileObject[] {cp});
    }

    private static final CompilerSettingsImpl settings = new CompilerSettingsImpl();

    private static final class CompilerSettingsImpl extends CompilerSettings {
        private String commandLine;
        @Override
        protected String buildCommandLine(FileObject file) {
            return commandLine;
        }

    }

    private static final BinaryForSourceQueryImpl binaryForSource = new BinaryForSourceQueryImpl();

    private static final class BinaryForSourceQueryImpl implements BinaryForSourceQueryImplementation {

        private BinaryForSourceQuery.Result result;

        @Override
        public BinaryForSourceQuery.Result findBinaryRoots(URL sourceRoot) {
            return result;
        }

    }

    private class OutputFileManager extends ForwardingJavaFileManager {

        public OutputFileManager(JavaFileManager fileManager) {
            super(fileManager);
        }

        @Override
        public JavaFileObject getJavaFileForOutput(Location location, String className, Kind kind, javax.tools.FileObject sibling) throws IOException {
            try {
                return new SimpleJavaFileObject(new URI("mem://" + className + kind.extension), kind) {
                    @Override
                    public OutputStream openOutputStream() throws IOException {
                        return FileUtil.createData(classRoot, className.replace(".", "/") + kind.extension).getOutputStream();
                    }
                };
            } catch (URISyntaxException ex) {
                throw new IOException(ex);
            }
        }
    }
}
