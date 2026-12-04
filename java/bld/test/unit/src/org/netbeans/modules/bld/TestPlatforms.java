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

import java.beans.PropertyChangeListener;
import java.lang.reflect.Field;
import java.net.URL;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.netbeans.api.java.classpath.ClassPath;
import org.netbeans.api.java.platform.JavaPlatform;
import org.netbeans.api.java.platform.JavaPlatformManager;
import org.netbeans.api.java.platform.Specification;
import org.netbeans.modules.java.platform.FallbackDefaultJavaPlatform;
import org.netbeans.modules.java.platform.implspi.JavaPlatformProvider;
import org.openide.filesystems.FileObject;
import org.openide.modules.SpecificationVersion;
import org.openide.util.test.MockLookup;

/**
 * Test doubles of the Java platform manager for the bld tests: a minimal
 * {@link JavaPlatform} and a {@link JavaPlatformProvider} offering it in
 * addition to the default platform.
 *
 * @author mbien
 */
public final class TestPlatforms {

    private TestPlatforms() {
    }

    /**
     * Installs a provider offering the given platforms (plus the default
     * platform) in the lookup the {@code JavaPlatformManager} reads.
     *
     * @param platforms the platforms to offer, in addition to the default
     */
    static void setInstalledPlatforms(JavaPlatform... platforms) {
        MockLookup.setInstances(new TestProvider(platforms));
    }

    /**
     * Forgets the {@code JavaPlatformManager} singleton so that the next
     * access creates a fresh manager.
     * <p>
     * The manager caches the provider set it saw on first use and only
     * re-queries the lookup on change events of <em>that</em> lookup, which
     * {@link #setInstalledPlatforms} replaces. Since the build system forks
     * one JVM per test class, the manager singleton otherwise persists
     * across test methods and would keep serving the stale provider set.
     */
    static void resetPlatformManager() {
        try {
            Field instance = JavaPlatformManager.class.getDeclaredField("instance");
            instance.setAccessible(true);
            instance.set(null, null);
        } catch (ReflectiveOperationException x) { //NOI18N
            throw new IllegalStateException("Could not reset JavaPlatformManager", x);
        }
    }

    /** A minimal {@link JavaPlatform} with the given {@code platform.ant.name}. */
    public static final class TestPlatform extends JavaPlatform {

        private static final Specification DEFAULT_SPEC =
                new Specification("JavaSE", new SpecificationVersion("21")); //NOI18N

        private final String antName;
        private final ClassPath boot;
        private final Specification specification;

        public TestPlatform(String antName) {
            this(antName, DEFAULT_SPEC, ClassPath.EMPTY);
        }

        public TestPlatform(String antName, ClassPath boot) {
            this(antName, DEFAULT_SPEC, boot);
        }

        public TestPlatform(String antName, Specification specification) {
            this(antName, specification, ClassPath.EMPTY);
        }

        public TestPlatform(String antName, Specification specification, ClassPath boot) {
            this.antName = antName;
            this.boot = boot;
            this.specification = specification;
        }

        @Override
        public String getDisplayName() {
            return antName;
        }

        @Override
        public Map<String, String> getProperties() {
            return Map.of("platform.ant.name", antName); //NOI18N
        }

        @Override
        public ClassPath getBootstrapLibraries() {
            return boot;
        }

        @Override
        public ClassPath getStandardLibraries() {
            return ClassPath.EMPTY;
        }

        @Override
        public String getVendor() {
            return "Test"; //NOI18N
        }

        @Override
        public Specification getSpecification() {
            return specification;
        }

        @Override
        public Collection<FileObject> getInstallFolders() {
            return Collections.emptySet();
        }

        @Override
        public FileObject findTool(String toolName) {
            return null;
        }

        @Override
        public ClassPath getSourceFolders() {
            return ClassPath.EMPTY;
        }

        @Override
        public List<URL> getJavadocFolders() {
            return Collections.emptyList();
        }

    }

    private static final class TestProvider implements JavaPlatformProvider {

        private final JavaPlatform[] platforms;

        TestProvider(JavaPlatform[] platforms) {
            this.platforms = platforms;
        }

        @Override
        public JavaPlatform[] getInstalledPlatforms() {
            JavaPlatform[] result = new JavaPlatform[platforms.length + 1];
            System.arraycopy(platforms, 0, result, 0, platforms.length);
            result[platforms.length] = FallbackDefaultJavaPlatform.getInstance();
            return result;
        }

        @Override
        public JavaPlatform getDefaultPlatform() {
            return FallbackDefaultJavaPlatform.getInstance();
        }

        @Override
        public void addPropertyChangeListener(PropertyChangeListener l) {
        }

        @Override
        public void removePropertyChangeListener(PropertyChangeListener l) {
        }

    }

}
