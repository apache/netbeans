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
package org.netbeans.modules.git.ui.repository;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.stream.Stream;
import org.eclipse.jgit.lib.Config;
import org.eclipse.jgit.storage.file.FileBasedConfig;
import org.eclipse.jgit.util.FS;
import org.eclipse.jgit.util.SystemReader;
import org.netbeans.junit.NbTestCase;

/**
 *
 * @author mbien
 */
public class OpenGlobalConfigurationActionTest extends NbTestCase {

    private File home;

    public OpenGlobalConfigurationActionTest(String name) {
        super(name);
    }

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        home = Files.createTempDirectory("open-global-config-test").toFile();
    }

    @Override
    protected void tearDown() throws Exception {
        try (Stream<Path> files = Files.walk(home.toPath())) {
            files.sorted(Comparator.reverseOrder()).forEach(f -> f.toFile().delete());
        }
        super.tearDown();
    }

    private File legacyFile() {
        return new File(home, ".gitconfig");
    }

    private SystemReader reader() {
        return new SystemReader.Delegate(SystemReader.getInstance()) {
            @Override
            public FileBasedConfig openUserConfig (Config base, FS fs) {
                return new FileBasedConfig(legacyFile(), fs);
            }

            @Override
            public Path getXdgConfigDirectory (FS fs) {
                return new File(home, ".config").toPath();
            }
        };
    }

    private File createFile(File f) throws Exception {
        f.getParentFile().mkdirs();
        assertTrue(f.createNewFile());
        return f;
    }

    public void testLegacyOnly() throws Exception {
        File legacy = createFile(legacyFile());
        assertEquals(legacy, OpenGlobalConfigurationAction.getGlobalConfigFile(reader()));
    }

    public void testXdgOnly() throws Exception {
        File xdg = createFile(new File(home, ".config/git/config"));
        assertEquals(xdg, OpenGlobalConfigurationAction.getGlobalConfigFile(reader()));
    }

    public void testLegacyWinsOverXdg() throws Exception {
        File legacy = createFile(legacyFile());
        createFile(new File(home, ".config/git/config"));
        assertEquals(legacy, OpenGlobalConfigurationAction.getGlobalConfigFile(reader()));
    }

    public void testNeitherExistsReturnsLegacy() throws Exception {
        assertEquals(legacyFile(), OpenGlobalConfigurationAction.getGlobalConfigFile(reader()));
    }
}
