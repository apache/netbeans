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
package org.netbeans.core.netigso;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import junit.framework.Test;
import org.netbeans.junit.NbModuleSuite;
import org.netbeans.junit.NbTestSuite;

/**
 * Verifies that the Netigso cache survives an AppImage-style relocation.
 */
public class CachingPreventsFileTouchesWithChangedHomeTest extends CachingPreventsFileTouchesTest {

    public CachingPreventsFileTouchesWithChangedHomeTest(String name) {
        super(name);
    }

    public static Test suite() throws IOException {
        Locale.setDefault(Locale.US);
        CountingSecurityManager.initialize("none", CountingSecurityManager.Mode.CHECK_READ, null);
        System.setProperty("org.netbeans.Stamps.level", "ALL");
        System.setProperty(NbModuleSuite.class.getName() + ".level", "FINE");
        System.setProperty("org.netbeans.core.netigso.level", "FINE");

        NbTestSuite suite = new NbTestSuite();
        suite.addTest(new Compile("testCompile"));
        NbModuleSuite.Configuration common = NbModuleSuite.emptyConfiguration().clusters("(?!ergonomics).*").enableClasspathModules(false)
                .gui(false).honorAutoloadEager(true);
        suite.addTest(NbModuleSuite.create(common.reuseUserDir(false)
                .addTest(CachingPreventsFileTouchesWithChangedHomeTest.class, "testInitUserDir")));
        suite.addTest(NbModuleSuite.create(common.reuseUserDir(true)
                .addTest(CachingPreventsFileTouchesWithChangedHomeTest.class, "testStartAgain")));
        suite.addTest(NbModuleSuite.create(common.reuseUserDir(true)
                .addTest(CachingPreventsFileTouchesWithChangedHomeTest.class, "testStartOnceMore")));
        suite.addTest(new CachingPreventsFileTouchesWithChangedHomeTest("testInMiddle"));
        suite.addTest(NbModuleSuite.create(common.reuseUserDir(true).addTest(
                CachingPreventsFileTouchesWithChangedHomeTest.class,
                "testReadAccess", "testVerifyActivatorExecuted", "testRememberCacheDir")));
        suite.addTest(new CachingPreventsFileTouchesWithChangedHomeTest("testCachesDontUseAbsolutePaths"));
        return suite;
    }

    @Override
    public void testInitUserDir() throws Exception {
        super.testInitUserDir();
        relocateInstallation();
    }

    private void relocateInstallation() throws IOException {
        File userDir = new File(System.getProperty("netbeans.user"));
        Path relocation = new File(userDir, "appimage-relocation").toPath();
        Files.createDirectories(relocation);

        Path home = link(relocation.resolve("home"), new File(System.getProperty("netbeans.home")).toPath());
        String dirs = System.getProperty("netbeans.dirs");
        assertNotNull("NetBeans clusters are configured", dirs);
        List<String> relocatedDirs = new ArrayList<>();
        int index = 0;
        for (String dir : dirs.split(File.pathSeparator)) {
            if (!dir.isEmpty()) {
                relocatedDirs.add(link(relocation.resolve("cluster" + index++), new File(dir).toPath()).toString());
            }
        }

        System.setProperty("netbeans.home", home.toString());
        System.setProperty("netbeans.dirs", String.join(File.pathSeparator, relocatedDirs));
    }

    private static Path link(Path link, Path target) throws IOException {
        Files.deleteIfExists(link);
        return Files.createSymbolicLink(link, target);
    }
}
