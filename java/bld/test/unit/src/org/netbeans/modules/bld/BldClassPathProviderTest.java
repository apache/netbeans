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

package org.netbeans.modules.bld;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import java.io.File;
import java.net.MalformedURLException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.util.Set;
import java.util.stream.Collectors;
import org.netbeans.api.java.classpath.ClassPath;
import org.netbeans.spi.java.classpath.support.ClassPathSupport;
import org.openide.filesystems.FileEvent;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;

/**
 * Tests for {@link BldClassPathProvider}: the mapping of the {@code lib/}
 * layout onto the NetBeans classpath types.
 *
 * @author mbien
 */
public class BldClassPathProviderTest extends AbstractBldTestCase {

    public BldClassPathProviderTest(String name) {
        super(name);
    }

    public void testCompileClassPathForMainSources() throws Exception {
        FileObject root = createFixture("cp-main");
        BldProject p = new BldProject(root);
        BldClassPathProvider provider = new BldClassPathProvider(p);
        ClassPath cp = provider.findClassPath(file(root, "src/main/java/toyapp/Main.java"), ClassPath.COMPILE);
        assertEquals(Set.of(
                url(root, "lib/compile/a.jar"),
                url(root, "lib/provided/p.jar"),
                url(root, "build/main")),
                urls(cp));
    }

    public void testCompileClassPathForTestSources() throws Exception {
        FileObject root = createFixture("cp-test");
        BldProject p = new BldProject(root);
        BldClassPathProvider provider = new BldClassPathProvider(p);
        ClassPath cp = provider.findClassPath(file(root, "src/test/java/toyapp/MainTest.java"), ClassPath.COMPILE);
        assertEquals(Set.of(
                url(root, "lib/compile/a.jar"),
                url(root, "lib/provided/p.jar"),
                url(root, "lib/test/t.jar"),
                url(root, "build/main"),
                url(root, "build/test")),
                urls(cp));
    }

    public void testExecuteClassPath() throws Exception {
        FileObject root = createFixture("cp-exec");
        BldProject p = new BldProject(root);
        BldClassPathProvider provider = new BldClassPathProvider(p);
        ClassPath cp = provider.findClassPath(file(root, "src/main/java/toyapp/Main.java"), ClassPath.EXECUTE);
        assertEquals(Set.of(
                url(root, "build/main"),
                url(root, "lib/compile/a.jar"),
                url(root, "lib/runtime/r.jar"),
                url(root, "lib/standalone/s.jar")),
                urls(cp));
    }

    public void testSourceClassPathForMainSources() throws Exception {
        FileObject root = createFixture("cp-src-main");
        BldProject p = new BldProject(root);
        BldClassPathProvider provider = new BldClassPathProvider(p);
        ClassPath cp = provider.findClassPath(file(root, "src/main/java/toyapp/Main.java"), ClassPath.SOURCE);
        assertEquals(Set.of(url(root, "src/main/java")), urls(cp));
    }

    public void testSourceClassPathForTestSources() throws Exception {
        FileObject root = createFixture("cp-src-test");
        BldProject p = new BldProject(root);
        BldClassPathProvider provider = new BldClassPathProvider(p);
        ClassPath cp = provider.findClassPath(file(root, "src/test/java/toyapp/MainTest.java"), ClassPath.SOURCE);
        assertEquals(Set.of(url(root, "src/test/java")), urls(cp));
    }

    public void testSourceClassPathForBuildSources() throws Exception {
        FileObject root = createFixture("cp-src-build");
        BldProject p = new BldProject(root);
        BldClassPathProvider provider = new BldClassPathProvider(p);
        ClassPath cp = provider.findClassPath(file(root, "src/bld/java/toyapp/Build.java"), ClassPath.SOURCE);
        assertEquals(Set.of(url(root, "src/bld/java")), urls(cp));
    }

    public void testBuildSourceCompileClassPathWithDistribution() throws Exception {
        FileObject root = createFixture("cp-build");
        // point the bld distribution (normally in the user home) into the workdir
        String oldHome = System.getProperty("user.home");
        System.setProperty("user.home", getWorkDir().getAbsolutePath());
        try {
            touch(getWorkDir(), ".bld/dist/bld-3.0.1.jar");
            touch(getWorkDir(), ".bld/dist/bld-3.0.1-sources.jar");
            touch(FileUtil.toFile(root), "lib/bld/tool.jar");
            BldProject p = new BldProject(root);
            BldClassPathProvider provider = new BldClassPathProvider(p);
            ClassPath cp = provider.findClassPath(file(root, "src/bld/java/toyapp/Build.java"), ClassPath.COMPILE);
            assertEquals(Set.of(
                    url(root, "lib/bld/tool.jar"),
                    distUrl("bld-3.0.1.jar")),
                    urls(cp));
        } finally {
            System.setProperty("user.home", oldHome);
        }
    }

    public void testBuildSourceCompileClassPathWithoutDistribution() throws Exception {
        FileObject root = createFixture("cp-build-node");
        // no distribution downloaded yet: the launcher-only wrapper jar is
        // the only jar in lib/bld and must not be on the classpath; point
        // the user home into the (distribution-less) workdir
        String oldHome = System.getProperty("user.home");
        System.setProperty("user.home", getWorkDir().getAbsolutePath());
        try {
            BldProject p = new BldProject(root);
            BldClassPathProvider provider = new BldClassPathProvider(p);
            assertEquals(ClassPath.EMPTY,
                    provider.findClassPath(file(root, "src/bld/java/toyapp/Build.java"), ClassPath.COMPILE));
        } finally {
            System.setProperty("user.home", oldHome);
        }
    }

    public void testUnmodelledTypesReturnNull() throws Exception {
        FileObject root = createFixture("cp-none");
        BldProject p = new BldProject(root);
        BldClassPathProvider provider = new BldClassPathProvider(p);
        assertNull(provider.findClassPath(file(root, "src/main/java/toyapp/Main.java"), "modules/boot")); //NOI18N
        assertNull(provider.findClassPath(file(root, "src/main/java/toyapp/Main.java"), "classpath/unrelated")); //NOI18N
    }

    public void testBootClassPathOfBldProject() throws Exception {
        FileObject root = createFixture("cp-boot");
        BldProject p = new BldProject(root);
        BldClassPathProvider provider = new BldClassPathProvider(p);
        // the content of the boot classpath is the bootstrap libraries of the
        // active platform (the JDK the test runs on here); only the identity
        // stability is asserted
        ClassPath boot = provider.findClassPath(file(root, "src/main/java/toyapp/Main.java"), ClassPath.BOOT);
        assertNotNull(boot);
        assertSame(boot, provider.findClassPath(file(root, "src/main/java/toyapp/Main.java"), ClassPath.BOOT));
        // the build script shares the platform's boot classpath
        assertSame(boot, provider.findClassPath(file(root, "src/bld/java/toyapp/Build.java"), ClassPath.BOOT));
    }

    public void testBootClassPathOfSelectedPlatform() throws Exception {
        FileObject root = createFixture("cp-boot-platform");
        URL rtJar = url(root, "lib/compile/a.jar");
        TestPlatforms.setInstalledPlatforms(
                new TestPlatforms.TestPlatform("foo", ClassPathSupport.createClassPath(rtJar)));
        BldProject p = new BldProject(root);
        BldClassPathProvider provider = new BldClassPathProvider(p);
        BldProjectSettings.setPlatformId(p, "foo");
        ClassPath boot = provider.findClassPath(file(root, "src/main/java/toyapp/Main.java"), ClassPath.BOOT);
        assertEquals(Set.of(rtJar), urls(boot));
    }

    public void testFileOutsideProject() throws Exception {
        // created before the fixture so the test filesystem's root listing includes it
        touch(getWorkDir(), "outside.txt");
        FileObject root = createFixture("cp-outside");
        BldProject p = new BldProject(root);
        BldClassPathProvider provider = new BldClassPathProvider(p);
        FileObject outside = FileUtil.toFileObject(new File(getWorkDir(), "outside.txt"));
        assertNotNull(outside);
        assertEquals(ClassPath.EMPTY, provider.findClassPath(outside, ClassPath.COMPILE));
    }

    public void testClassPathIdentityIsStable() throws Exception {
        FileObject root = createFixture("cp-identity");
        BldProject p = new BldProject(root);
        BldClassPathProvider provider = new BldClassPathProvider(p);
        FileObject main = file(root, "src/main/java/toyapp/Main.java");
        // the parser relies on identity stability across queries
        ClassPath compile = provider.findClassPath(main, ClassPath.COMPILE);
        assertSame(compile, provider.findClassPath(main, ClassPath.COMPILE));
        // all files of the same source kind share one instance
        assertSame(compile, provider.findClassPath(file(root, "src/main/java"), ClassPath.COMPILE));
        // a different type is a different, equally stable instance
        ClassPath source = provider.findClassPath(main, ClassPath.SOURCE);
        assertNotSame(compile, source);
        assertSame(source, provider.findClassPath(main, ClassPath.SOURCE));
    }

    public void testClassPathInvalidatedWhenLibraryJarAdded() throws Exception {
        FileObject root = createFixture("cp-invalidate");
        BldProject p = new BldProject(root);
        BldClassPathProvider provider = new BldClassPathProvider(p);
        FileObject main = file(root, "src/main/java/toyapp/Main.java");
        ClassPath before = provider.findClassPath(main, ClassPath.COMPILE);
        // add a jar through the raw filesystem; rescan the containing folder
        // so the file object exists (manual refresh does not recurse into
        // subfolders, and the periodic refresher is disabled in the test)
        new File(FileUtil.toFile(root), "lib/compile/extra.jar").createNewFile();
        file(root, "lib/compile").refresh();
        // deliver the event the periodic refresher would deliver in the IDE
        provider.fileDataCreated(new FileEvent(file(root, "lib/compile/extra.jar")));
        ClassPath after = provider.findClassPath(main, ClassPath.COMPILE);
        assertNotSame(before, after);
        assertTrue(urls(after).contains(url(root, "lib/compile/extra.jar")));
    }

    private static FileObject file(FileObject root, String rel) {
        FileObject fo = root.getFileObject(rel);
        assertNotNull(fo);
        return fo;
    }

    private URL distUrl(String name) throws URISyntaxException, MalformedURLException, java.io.IOException {
        File f = new File(getWorkDir(), ".bld/dist/" + name);
        assertTrue(f.isFile());
        return new URI("jar:" + f.toURI() + "!/").toURL();
    }

    private static URL url(FileObject root, String rel) {
        FileObject fo = root.getFileObject(rel);
        assertNotNull(fo);
        return classPathUrl(fo);
    }

    private static Set<URL> urls(ClassPath cp) {
        return cp.entries().stream().map(ClassPath.Entry::getURL).collect(Collectors.toSet());
    }

    private static URL classPathUrl(FileObject fo) {
        if (fo.isData()) {
            try {
                return new URI("jar:" + fo.toURL() + "!/").toURL();
            } catch (URISyntaxException | MalformedURLException ex) {
                throw new AssertionError(ex);
            }
        }
        return fo.toURL();
    }

}
