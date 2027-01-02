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

import java.net.MalformedURLException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.util.Set;
import java.util.stream.Collectors;
import org.netbeans.api.java.classpath.ClassPath;
import org.netbeans.api.java.classpath.GlobalPathRegistry;
import org.openide.filesystems.FileObject;

/**
 * Tests for {@link BldProjectOpenedHook}: the registration of the project
 * classpaths in the {@link GlobalPathRegistry} on open and their
 * unregistration on close.
 *
 * @author mbien
 */
public class BldProjectOpenedHookTest extends AbstractBldTestCase {

    public BldProjectOpenedHookTest(String name) {
        super(name);
    }

    public void testRegisterAndUnregisterOnOpenClose() throws Exception {
        FileObject root = createFixture("gpr");
        // keep the test hermetic: no real user home, so no bld distribution
        String oldHome = System.getProperty("user.home");
        System.setProperty("user.home", getWorkDir().getAbsolutePath());
        try {
            BldProject p = new BldProject(root);
            BldProjectOpenedHook hook = p.getLookup().lookup(BldProjectOpenedHook.class);
            assertNotNull(hook);
            GlobalPathRegistry gpr = GlobalPathRegistry.getDefault();
            hook.projectOpened();
            try {
                Set<URL> sources = urlsOf(gpr.getPaths(ClassPath.SOURCE));
                assertTrue(sources.contains(url(root, "src/bld/java")));
                assertTrue(sources.contains(url(root, "src/main/java")));
                assertTrue(sources.contains(url(root, "src/test/java")));

                Set<URL> compile = urlsOf(gpr.getPaths(ClassPath.COMPILE));
                assertTrue(compile.contains(url(root, "lib/compile/a.jar")));
                assertTrue(compile.contains(url(root, "lib/test/t.jar")));
                assertTrue(compile.contains(url(root, "build/main")));
                // the launcher-only wrapper jar is not a project dependency
                assertFalse(compile.contains(url(root, "lib/bld/bld-wrapper.jar")));

                Set<URL> execute = urlsOf(gpr.getPaths(ClassPath.EXECUTE));
                assertTrue(execute.contains(url(root, "lib/runtime/r.jar")));
            } finally {
                hook.projectClosed();
            }
            assertFalse(urlsOf(gpr.getPaths(ClassPath.SOURCE)).contains(url(root, "src/main/java")));
            assertFalse(urlsOf(gpr.getPaths(ClassPath.COMPILE)).contains(url(root, "lib/compile/a.jar")));
            assertFalse(urlsOf(gpr.getPaths(ClassPath.EXECUTE)).contains(url(root, "lib/runtime/r.jar")));
        } finally {
            System.setProperty("user.home", oldHome);
        }
    }

    private static FileObject file(FileObject root, String rel) {
        FileObject fo = root.getFileObject(rel);
        assertNotNull(fo);
        return fo;
    }

    private static URL url(FileObject root, String rel) {
        FileObject fo = file(root, rel);
        return classPathUrl(fo);
    }

    private static Set<URL> urlsOf(Set<ClassPath> classpaths) {
        return classpaths.stream()
                .flatMap(cp -> cp.entries().stream())
                .map(ClassPath.Entry::getURL)
                .collect(Collectors.toSet());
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
