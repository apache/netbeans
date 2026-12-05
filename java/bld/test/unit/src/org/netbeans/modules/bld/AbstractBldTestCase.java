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

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import org.netbeans.junit.NbTestCase;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;
import org.openide.filesystems.LocalFileSystem;
import org.openide.filesystems.Repository;

/**
 * Base class for tests of the bld project support. Provides the workdir-based
 * bld project fixture.
 *
 * @author mbien
 */
public abstract class AbstractBldTestCase extends NbTestCase {

    private static final Logger LOGGER = Logger.getLogger(AbstractBldTestCase.class.getName());

    protected static final String BUILD_CLASS = "toyapp.Build"; //NOI18N

    private LocalFileSystem localFs;

    public AbstractBldTestCase(String name) {
        super(name);
    }

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        // a fresh Java platform manager per test method, so that a provider
        // installed in the test body is seen by it
        TestPlatforms.resetPlatformManager();
        File workdir = getWorkDir();
        clearWorkDir();
        // A bare unit-test JVM has no OSGi runtime, so no disk filesystem is
        // registered in the Repository and FileUtil.toFileObject() returns
        // null for files on disk. Register a LocalFileSystem rooted at the
        // test workdir, the same way other platform tests do (see e.g. the
        // j2ee TestUtil classes).
        localFs = new LocalFileSystem();
        localFs.setRootDirectory(workdir);
        Repository.getDefault().addFileSystem(localFs);
    }

    @Override
    protected void tearDown() throws Exception {
        try {
            if (localFs != null) {
                try {
                    Repository.getDefault().removeFileSystem(localFs);
                } catch (Exception x) { //NOI18N
                    LOGGER.log(Level.FINE, "Could not remove test filesystem", x);
                }
            }
        } finally {
            super.tearDown();
        }
    }

    /**
     * Creates a minimal bld project under the given directory name:
     * <pre>
     * &lt;dir&gt;/
     *   bld                                  wrapper script
     *   lib/bld/bld-wrapper.properties       marker
     *   src/bld/java/toyapp/Build.java       build class, name = "toy"
     *   src/main/java/toyapp/Main.java
     *   src/test/java/toyapp/MainTest.java
     *   lib/compile/{a.jar, b-sources.jar, c-javadoc.jar}
     *   lib/provided/p.jar
     *   lib/test/t.jar
     *   lib/runtime/r.jar
     *   lib/standalone/s.jar
     *   build/main/, build/test/
     * </pre>
     */
    protected FileObject createFixture(String dirName) throws IOException {
        File dir = new File(getWorkDir(), dirName);
        assertTrue(dir.mkdirs());
        write(dir, "bld", "#!/bin/sh\nexec java -jar lib/bld/bld-wrapper.jar \"$0\" --build " + BUILD_CLASS + " \"$@\"\n");
        write(dir, "lib/bld/bld-wrapper.properties", """
                                                     bld.downloadExtensionJavadoc=false
                                                     bld.downloadExtensionSources=true
                                                     bld.downloadLocation=
                                                     bld.extensions=
                                                     bld.javaOptions=
                                                     bld.javacOptions=
                                                     bld.repositories=MAVEN_CENTRAL,RIFE2_RELEASES
                                                     bld.sourceDirectories=
                                                     bld.version=3.0.1
                                                     """);
        touch(dir, "lib/bld/bld-wrapper.jar");
        write(dir, "src/bld/java/toyapp/Build.java", """
                                                     package toyapp;
                                                     public class Build {
                                                         String name = "toy";
                                                     }
                                                     """);
        write(dir, "src/main/java/toyapp/Main.java", "package toyapp;\npublic class Main {}\n");
        write(dir, "src/test/java/toyapp/MainTest.java", "package toyapp;\npublic class MainTest {}\n");
        touch(dir, "lib/compile/a.jar");
        touch(dir, "lib/compile/b-sources.jar");
        touch(dir, "lib/compile/c-javadoc.jar");
        touch(dir, "lib/provided/p.jar");
        touch(dir, "lib/test/t.jar");
        touch(dir, "lib/runtime/r.jar");
        touch(dir, "lib/standalone/s.jar");
        mkdir(dir, "build/main");
        mkdir(dir, "build/test");
        return FileUtil.toFileObject(dir);
    }

    protected static File child(File dir, String rel) {
        return new File(dir, rel);
    }

    protected static void write(File dir, String rel, String content) throws IOException {
        File f = child(dir, rel);
        Files.createDirectories(f.getParentFile().toPath());
        Files.write(f.toPath(), content.getBytes(StandardCharsets.UTF_8));
    }

    protected static void touch(File dir, String rel) throws IOException {
        File f = child(dir, rel);
        Files.createDirectories(f.getParentFile().toPath());
        assertTrue(f.createNewFile());
    }

    protected static void mkdir(File dir, String rel) throws IOException {
        assertTrue(child(dir, rel).mkdirs());
    }

}
