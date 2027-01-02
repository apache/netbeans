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
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;
import junit.framework.Test;
import junit.framework.TestResult;
import org.netbeans.junit.NbModuleSuite;
import org.netbeans.junit.NbTestSuite;
import org.openide.modules.Places;

/**
 * Verifies that the Netigso cache survives an AppImage-style relocation.
 */
public class CachingPreventsFileTouchesWithChangedHomeTest extends CachingPreventsFileTouchesTest {
    private static String originalHome;
    private static String originalDirs;
    private static String originalClusterPath;
    private static Path copiedInstall;

    public CachingPreventsFileTouchesWithChangedHomeTest(String name) {
        super(name);
    }

    public static Test suite() throws IOException {
        Locale.setDefault(Locale.US);
        CountingSecurityManager.initialize("none", CountingSecurityManager.Mode.CHECK_READ, null);
        System.setProperty("org.netbeans.Stamps.level", "FINE");
        System.setProperty(NbModuleSuite.class.getName() + ".level", "FINE");
        System.setProperty("org.netbeans.core.netigso.level", "FINE");

        NbTestSuite suite = new NbTestSuite();
        prepareFirstLaunch(Path.of("nbbuild/netbeans").toAbsolutePath());
        suite.addTest(new Compile("testCompile"));
        NbModuleSuite.Configuration common = NbModuleSuite.emptyConfiguration().clusters("(?!ergonomics).*").enableClasspathModules(false)
                .gui(false).honorAutoloadEager(true);
        suite.addTest(withProperties(NbModuleSuite.create(common.reuseUserDir(false)
                .addTest(CachingPreventsFileTouchesWithChangedHomeTest.class, "testInitUserDir")),
                copiedHome(), copiedDirs(), copiedClusterPath()));
        suite.addTest(withProperties(NbModuleSuite.create(common.reuseUserDir(true)
                .addTest(CachingPreventsFileTouchesWithChangedHomeTest.class, "testStartAgain")),
                originalHome, originalDirs, originalClusterPath));
        suite.addTest(withProperties(NbModuleSuite.create(common.reuseUserDir(true)
                .addTest(CachingPreventsFileTouchesWithChangedHomeTest.class, "testStartOnceMore")),
                originalHome, originalDirs, originalClusterPath));
        suite.addTest(new CachingPreventsFileTouchesWithChangedHomeTest("testInMiddle"));
        suite.addTest(withProperties(NbModuleSuite.create(common.reuseUserDir(true).addTest(
                CachingPreventsFileTouchesWithChangedHomeTest.class,
                "testVerifyActivatorExecuted", "testRelocationDoesNotInvalidateStamp", "testRememberCacheDir")),
                originalHome, originalDirs, originalClusterPath));
        return suite;
    }

    @Override
    public void testInitUserDir() throws Exception {
        Path copied = Path.of(System.getProperty("appimage.copied.install"));
        assertEquals("First launch uses copied installation",
                copied.resolve("platform").toString(), System.getProperty("netbeans.home"));
        super.testInitUserDir();
    }

    private static void prepareFirstLaunch(Path installTarget) throws IOException {
        Path homeTarget = installTarget.resolve("platform");
        originalHome = homeTarget.toString();
        originalClusterPath = System.getProperty("cluster.path.final");
        List<Path> clusterTargets;
        try (var stream = Files.list(installTarget)) {
            clusterTargets = stream.filter(Files::isDirectory)
                    .filter(path -> !path.getFileName().toString().equals("platform"))
                    .filter(path -> !path.getFileName().toString().equals("ergonomics"))
                    .filter(path -> Files.isDirectory(path.resolve("modules")))
                    .collect(Collectors.toList());
        }
        originalDirs = clusterTargets.stream().map(Path::toString)
                .collect(Collectors.joining(File.pathSeparator));
        if (originalClusterPath == null) {
            originalClusterPath = originalHome + File.pathSeparator + originalDirs;
        }
        Path relocation = Files.createTempDirectory("netigso-appimage-");
        Files.createDirectories(relocation);

        copiedInstall = relocation.resolve("netbeans");
        deleteTreeIfExists(copiedInstall);
        copyTree(installTarget, copiedInstall);
        String copiedClusterPath = copiedInstall.resolve("platform") + File.pathSeparator
                + clusterTargets.stream()
                        .map(path -> copiedInstall.resolve(installTarget.relativize(path)).toString())
                        .collect(Collectors.joining(File.pathSeparator));
        System.setProperty("appimage.original.home", originalHome);
        System.setProperty("appimage.original.dirs", originalDirs);
        System.setProperty("appimage.original.cluster.path", originalClusterPath == null ? "" : originalClusterPath);
        System.setProperty("appimage.original.all.clusters", System.getProperty("all.clusters", ""));
        System.setProperty("appimage.copied.install", copiedInstall.toString());
        System.setProperty("appimage.copied.cluster.path", copiedClusterPath);

        List<String> relocatedDirs = new ArrayList<>();
        Path relocatedHome = copiedInstall.resolve(installTarget.relativize(homeTarget));
        for (String dir : originalDirs.split(File.pathSeparator)) {
            if (!dir.isEmpty()) {
                Path target = new File(dir).toPath();
                if (!target.startsWith(installTarget)) {
                    throw new IOException("Cluster is outside the installation: " + target);
                }
                relocatedDirs.add(copiedInstall.resolve(installTarget.relativize(target)).toString());
            }
        }

        System.setProperty("netbeans.home", relocatedHome.toString());
        String copiedDirs = String.join(File.pathSeparator, relocatedDirs);
        System.setProperty("netbeans.dirs", copiedDirs);
        System.setProperty("appimage.copied.dirs", copiedDirs);
        System.setProperty("cluster.path.final", copiedClusterPath);
    }

    private static String copiedHome() {
        return Path.of(System.getProperty("appimage.copied.install")).resolve("platform").toString();
    }

    private static String copiedDirs() {
        return System.getProperty("appimage.copied.dirs");
    }

    private static String copiedClusterPath() {
        return System.getProperty("appimage.copied.cluster.path");
    }

    private static Test withProperties(Test test, String home, String dirs, String clusterPath) {
        return new Test() {
            @Override
            public int countTestCases() {
                return test.countTestCases();
            }

            @Override
            public void run(TestResult result) {
                System.setProperty("netbeans.home", home);
                System.setProperty("netbeans.dirs", dirs);
                System.setProperty("cluster.path.final", clusterPath);
                test.run(result);
            }
        };
    }

    @Override
    public void testInMiddle() {
        super.testInMiddle();
        Path copied = Path.of(System.getProperty("appimage.copied.install"));
        try {
            deleteTree(copied);
        } catch (IOException ex) {
            throw new IllegalStateException("Cannot purge first-launch installation", ex);
        }
        assertFalse("Copied installation purged", Files.exists(copied));
        System.setProperty("netbeans.home", System.getProperty("appimage.original.home"));
        System.setProperty("netbeans.dirs", System.getProperty("appimage.original.dirs"));
        System.getProperties().remove("cluster.path.final");
        System.setProperty("all.clusters",
                Path.of(System.getProperty("appimage.original.home")).getParent().toString());
    }

    @Override
    public void testStartAgain() throws Exception {
        assertEquals("Second launch uses original installation",
                System.getProperty("appimage.original.home"), System.getProperty("netbeans.home"));
        super.testStartAgain();
    }

    public void testRelocationDoesNotInvalidateStamp() throws IOException {
        Path checksum = new File(Places.getCacheDirectory(), "lastModified/all-checksum.txt").toPath();
        assertTrue("Cache checksum exists", Files.isRegularFile(checksum));
        String content = Files.readString(checksum);
        assertFalse("Cache checksum must not contain an absolute netbeans.home",
                content.contains("netbeans.home="));
    }

    private static void copyTree(Path source, Path target) throws IOException {
        Files.walkFileTree(source, new SimpleFileVisitor<Path>() {
            @Override
            public java.nio.file.FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) throws IOException {
                Files.createDirectories(target.resolve(source.relativize(dir)));
                return java.nio.file.FileVisitResult.CONTINUE;
            }

            @Override
            public java.nio.file.FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                Files.copy(file, target.resolve(source.relativize(file)), StandardCopyOption.REPLACE_EXISTING);
                return java.nio.file.FileVisitResult.CONTINUE;
            }
        });
    }

    private static void deleteTree(Path root) throws IOException {
        Files.walkFileTree(root, new SimpleFileVisitor<Path>() {
            @Override
            public java.nio.file.FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                Files.delete(file);
                return java.nio.file.FileVisitResult.CONTINUE;
            }

            @Override
            public java.nio.file.FileVisitResult postVisitDirectory(Path dir, IOException exception) throws IOException {
                if (exception != null) {
                    throw exception;
                }
                Files.delete(dir);
                return java.nio.file.FileVisitResult.CONTINUE;
            }
        });
    }

    private static void deleteTreeIfExists(Path root) throws IOException {
        if (Files.exists(root)) {
            deleteTree(root);
        }
    }
}
