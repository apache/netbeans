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
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.MalformedURLException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.netbeans.api.java.classpath.ClassPath;
import org.netbeans.api.java.classpath.JavaClassPathConstants;
import org.netbeans.api.java.platform.JavaPlatformManager;
import org.netbeans.spi.java.classpath.ClassPathProvider;
import org.netbeans.spi.java.classpath.support.ClassPathSupport;
import org.openide.filesystems.FileAttributeEvent;
import org.openide.filesystems.FileChangeListener;
import org.openide.filesystems.FileEvent;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileRenameEvent;
import org.openide.filesystems.FileUtil;
import org.openide.util.WeakListeners;

/**
 * The classpaths of a bld project, derived from the {@code lib/} layout:
 * <ul>
 * <li>{@code lib/compile} + {@code lib/provided} — compile classpath</li>
 * <li>{@code lib/test} — additionally on the test compile classpath</li>
 * <li>{@code lib/runtime} / {@code lib/standalone} — additionally on the
 * execute/debug classpath</li>
 * <li>{@code lib/<scope>/modules} — module path</li>
 * </ul>
 * The compiled class output directories ({@code build/main},
 * {@code build/test}) are part of the compile classpath, so classes produced
 * by {@code bld build} are visible to the editor. {@code -sources.jar} and
 * {@code -javadoc.jar} artifacts are excluded.
 *
 * @author mbien
 */
final class BldClassPathProvider implements ClassPathProvider, FileChangeListener {

    private static final Logger LOGGER = Logger.getLogger(BldClassPathProvider.class.getName());

    /** Wrapper properties key holding the bld distribution version. */
    private static final String PROP_BLD_VERSION = "bld.version"; //NOI18N
    /** Relative location of the bld distribution directory under the user home. */
    private static final String BLD_DIST_DIR = ".bld/dist"; //NOI18N
    /** Name of the launcher-only wrapper jar; never on any classpath. */
    private static final String WRAPPER_JAR = "bld-wrapper.jar"; //NOI18N

    private static final String[] MAIN_SCOPES = {"compile", "provided"};
    private static final String[] TEST_SCOPES = {"compile", "provided", "test"};
    private static final String[] EXECUTE_SCOPES = {"compile", "runtime", "standalone"};
    private static final String[] ALL_SCOPES = {"compile", "provided", "test", "runtime", "standalone"};

    private final BldProject project;
    private final BldModel model;

    /**
     * Cached classpath instances, keyed by a (type, source kind)
     * discriminator; see the class javadoc for the invalidation rules.
     */
    private final Map<String, ClassPath> cache = new HashMap<>();

    BldClassPathProvider(BldProject project) {
        this.project = project;
        this.model = project.getModel();
        model.addPropertyChangeListener((PropertyChangeListener) e -> invalidate());
        File dir = FileUtil.toFile(project.getProjectDirectory());
        if (dir != null) {
            FileUtil.addFileChangeListener(this, dir);
        }
        // the boot classpath follows the platform selected for the project
        JavaPlatformManager platformManager = JavaPlatformManager.getDefault();
        platformManager.addPropertyChangeListener(WeakListeners.propertyChange(e -> invalidate(), platformManager));
    }

    @Override
    public ClassPath findClassPath(FileObject file, String type) {
        if (file == null || !ownsFile(file)) {
            return ClassPath.EMPTY;
        }
        FileObject bldSrc = model.srcBldJava();
        if (isUnder(bldSrc, file)) {
            // the build script is compiled against the bld tooling, not the project
            return switch (type) {
                case ClassPath.COMPILE, ClassPath.EXECUTE -> path("bld-tool", this::bldToolClassPath);
                case ClassPath.SOURCE -> path("bld-src", () -> ClassPathSupport.createClassPath(bldSrc));
                case ClassPath.BOOT -> path("boot", this::bootClassPath);
                default -> null;
            };
        }
        boolean testSource = isUnder(model.srcTestJava(), file);
        String kind = testSource ? "test" : "main";
        switch (type) {
            case ClassPath.COMPILE -> {
                return path("compile:" + kind, () -> {
                    List<URL> cp = new ArrayList<>();
                    addScopeJars(cp, testSource ? TEST_SCOPES : MAIN_SCOPES);
                    addDirectory(cp, model.buildMain());
                    if (testSource) {
                        addDirectory(cp, model.buildTest());
                    }
                    return ClassPathSupport.createClassPath(cp.toArray(URL[]::new));
                });
            }
            case ClassPath.EXECUTE -> {
                return path("execute", () -> {
                    List<URL> cp = new ArrayList<>();
                    addDirectory(cp, model.buildMain());
                    addScopeJars(cp, EXECUTE_SCOPES);
                    return ClassPathSupport.createClassPath(cp.toArray(URL[]::new));
                });
            }
            case ClassPath.SOURCE -> {
                FileObject root = testSource ? model.srcTestJava() : model.srcMainJava();
                if (!isUnder(root, file)) {
                    return ClassPath.EMPTY;
                }
                return path("source:" + kind, () -> ClassPathSupport.createClassPath(root));
            }
            case JavaClassPathConstants.MODULE_COMPILE_PATH, JavaClassPathConstants.MODULE_CLASS_PATH -> {
                // both module path types carry the same content
                return path("modules", () -> {
                    List<URL> cp = new ArrayList<>();
                    addScopeModules(cp);
                    return ClassPathSupport.createClassPath(cp.toArray(URL[]::new));
                });
            }
            case ClassPath.BOOT -> {
                return path("boot", this::bootClassPath);
            }
            default -> {
                return null;
            }
        }
    }

    /**
     * The boot classpath: the bootstrap libraries of the project's active
     * Java platform, typically empty for Java 9+ platforms whose runtime
     * image is not addressed through a boot classpath.
     */
    private ClassPath bootClassPath() {
        ClassPath bootLibraries = BldProjectSettings.getActivePlatform(project).getBootstrapLibraries();
        List<URL> cp = new ArrayList<>();
        for (ClassPath.Entry entry : bootLibraries.entries()) {
            URL url = entry.getURL();
            if (url != null && !cp.contains(url)) {
                cp.add(url);
            }
        }
        return cp.isEmpty() ? ClassPath.EMPTY : ClassPathSupport.createClassPath(cp.toArray(URL[]::new));
    }

    /**
     * Returns the cached classpath for the given key, building and caching
     * it on first use after the last invalidation.
     */
    private ClassPath path(String key, Supplier<ClassPath> builder) {
        synchronized (cache) {
            return cache.computeIfAbsent(key, k -> builder.get());
        }
    }

    private void invalidate() {
        synchronized (cache) {
            cache.clear();
        }
    }

    /**
     * The classpath of the build script: the jars of {@code lib/bld}
     * (locally installed bld extensions) without the wrapper jar, plus the
     * bld distribution jar from {@code ~/.bld/dist} if it has been
     * downloaded by the wrapper.
     */
    private ClassPath bldToolClassPath() {
        List<URL> cp = new ArrayList<>();
        FileObject libBld = BldProject.findFile(project.getProjectDirectory(), "lib/bld"); //NOI18N
        if (libBld != null && libBld.isFolder()) {
            for (FileObject child : libBld.getChildren()) {
                String name = child.getNameExt();
                if (child.isData()
                        && name.endsWith(".jar") //NOI18N
                        && !name.equals(WRAPPER_JAR)
                        && !name.endsWith("-sources.jar") //NOI18N
                        && !name.endsWith("-javadoc.jar")) { //NOI18N
                    addUrl(cp, child);
                }
            }
        }
        String version = wrapperVersion();
        if (version != null) {
            // The distribution lives in the user home, outside the project.
            // Build the classpath URL directly from the file instead of
            // resolving it through the filesystem: the user home is not
            // necessarily mapped to a FileObject, and the jar may have been
            // downloaded by the wrapper only recently.
            File distJar = new File(System.getProperty("user.home"), BLD_DIST_DIR + "/bld-" + version + ".jar"); //NOI18N
            if (distJar.isFile()) {
                try {
                    addUrl(cp, new URI("jar:" + distJar.toURI() + "!/").toURL()); //NOI18N
                } catch (URISyntaxException | MalformedURLException ex) {
                    LOGGER.log(Level.FINE, "Cannot build classpath URL for bld distribution " + distJar, ex);
                }
            }
        }
        return cp.isEmpty() ? ClassPath.EMPTY : ClassPathSupport.createClassPath(cp.toArray(URL[]::new));
    }

    /**
     * The bld distribution version pinned in the wrapper properties
     * ({@code bld.version}), or {@code null} if unknown.
     */
    private String wrapperVersion() {
        FileObject props = BldProject.findFile(project.getProjectDirectory(), BldProject.WRAPPER_MARKER_REL);
        if (props == null) {
            return null;
        }
        try (InputStream in = props.getInputStream()) {
            Properties p = new Properties();
            p.load(in);
            String v = p.getProperty(PROP_BLD_VERSION);
            if (v != null) {
                v = v.strip();
                if (!v.isEmpty()) {
                    return v;
                }
            }
        } catch (IOException ex) {
            LOGGER.log(Level.FINE, "Cannot read bld wrapper properties", ex);
        }
        return null;
    }

    /**
     * Filesystem-based containment check; a nested bld project inside a bld
     * project would be attributed to the outer one (not expected in practice).
     */
    private boolean ownsFile(FileObject file) {
        FileObject dir = project.getProjectDirectory();
        return dir.equals(file) || FileUtil.isParentOf(dir, file);
    }

    private static boolean isUnder(FileObject root, FileObject file) {
        return root != null && (root.equals(file) || FileUtil.isParentOf(root, file));
    }

    private void addScopeJars(List<URL> cp, String[] scopes) {
        for (String scope : scopes) {
            FileObject scopeDir = BldProject.findFile(project.getProjectDirectory(), "lib/" + scope); //NOI18N
            if (scopeDir == null || !scopeDir.isFolder()) {
                continue;
            }
            for (FileObject child : scopeDir.getChildren()) {
                String name = child.getNameExt();
                if (child.isData()
                        && name.endsWith(".jar") //NOI18N
                        && !name.endsWith("-sources.jar") //NOI18N
                        && !name.endsWith("-javadoc.jar")) { //NOI18N
                    addUrl(cp, child);
                }
            }
        }
    }

    private void addScopeModules(List<URL> cp) {
        for (String scope : ALL_SCOPES) {
            FileObject modules = BldProject.findFile(project.getProjectDirectory(), "lib/" + scope + "/modules"); //NOI18N
            if (modules == null || !modules.isFolder()) {
                continue;
            }
            for (FileObject child : modules.getChildren()) {
                addUrl(cp, child);
            }
        }
    }

    private static void addDirectory(List<URL> cp, FileObject dir) {
        if (dir != null && dir.isFolder()) {
            addUrl(cp, dir);
        }
    }

    private static void addUrl(List<URL> cp, FileObject fo) {
        addUrl(cp, classPathUrl(fo));
    }

    private static void addUrl(List<URL> cp, URL u) {
        if (u != null && !cp.contains(u)) {
            cp.add(u);
        }
    }

    /**
     * The classpath URL of the given FileObject: a jar-protocol URL for
     * jars, a plain file URL for directories.
     */
    private static URL classPathUrl(FileObject fo) {
        if (fo.isData()) {
            try {
                return new URI("jar:" + fo.toURL() + "!/").toURL(); //NOI18N
            } catch (URISyntaxException | MalformedURLException ex) {
                return null;
            }
        }
        return fo.toURL();
    }

    // --- FileChangeListener ---
    //
    // The whole project directory is watched (cf. BldSources). Only events
    // that can change the classpath contents invalidate the cache: any event
    // under lib/ (dependency jars, wrapper properties) and any folder event
    // anywhere (source roots and build directories may appear or disappear).
    // Plain data events in the sources (editing) keep the cache, so typing
    // does not disturb classpath identity.

    @Override
    public void fileFolderCreated(FileEvent fe) {
        invalidate();
    }

    @Override
    public void fileDataCreated(FileEvent fe) {
        invalidateIfUnderLib(fe.getFile());
    }

    @Override
    public void fileChanged(FileEvent fe) {
        invalidateIfUnderLib(fe.getFile());
    }

    @Override
    public void fileDeleted(FileEvent fe) {
        FileObject f = fe.getFile();
        if (f == null || f.isFolder() || isUnderLib(f)) {
            invalidate();
        }
    }

    @Override
    public void fileRenamed(FileRenameEvent fe) {
        FileObject f = fe.getFile();
        if (f == null || f.isFolder() || isUnderLib(f)) {
            invalidate();
        }
    }

    @Override
    public void fileAttributeChanged(FileAttributeEvent fe) {
        // ignore
    }

    private boolean isUnderLib(FileObject f) {
        if (f == null) {
            return false;
        }
        FileObject lib = BldProject.findFile(project.getProjectDirectory(), "lib"); //NOI18N
        return lib != null && (lib.equals(f) || FileUtil.isParentOf(lib, f));
    }

    private void invalidateIfUnderLib(FileObject f) {
        if (isUnderLib(f)) {
            invalidate();
        }
    }

}
