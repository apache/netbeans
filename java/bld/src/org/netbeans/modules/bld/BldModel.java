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
import java.beans.PropertyChangeSupport;
import java.io.File;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.json.simple.JSONObject;
import org.openide.filesystems.FileAttributeEvent;
import org.openide.filesystems.FileChangeListener;
import org.openide.filesystems.FileEvent;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileRenameEvent;
import org.openide.filesystems.FileUtil;
import org.openide.util.RequestProcessor;

/**
 * The model of a bld project.
 * <p>
 * Starts out from the conventional bld layout (filesystem defaults) and is
 * asynchronously enriched with the authoritative configuration read from the
 * bld MCP server ({@code bld://project} resource). If the MCP server cannot
 * be reached (no JDK, no network, ...), the conventional defaults remain in
 * effect, so the MCP enrichment is never a hard dependency.
 * <p>
 * The model is refreshed on project load and whenever the bld wrapper or the
 * build class file changes.
 *
 * @author mbien
 */
final class BldModel implements FileChangeListener {

    /** Conventional location of the build script sources. */
    public static final String DIR_SRC_BLD_JAVA = "src/bld/java"; //NOI18N
    /** Conventional location of the main sources. */
    public static final String DIR_SRC_MAIN_JAVA = "src/main/java"; //NOI18N
    /** Conventional location of the test sources. */
    public static final String DIR_SRC_TEST_JAVA = "src/test/java"; //NOI18N
    /** Conventional location of the compiled main classes. */
    public static final String DIR_BUILD_MAIN = "build/main"; //NOI18N
    /** Conventional location of the compiled test classes. */
    public static final String DIR_BUILD_TEST = "build/test"; //NOI18N

    private static final String KEY_SRC_MAIN_JAVA = "srcMainJava"; //NOI18N
    private static final String KEY_SRC_TEST_JAVA = "srcTestJava"; //NOI18N
    private static final String KEY_BUILD_MAIN = "buildMain"; //NOI18N
    private static final String KEY_BUILD_TEST = "buildTest"; //NOI18N

    /** Property fired when the model has been (re)loaded from the MCP server. */
    public static final String PROP_MODEL = "model"; //NOI18N

    private static final Logger LOGGER = Logger.getLogger(BldModel.class.getName());
    private static final RequestProcessor RP = new RequestProcessor("bld-model", 2);

    private final BldProject project;
    private final PropertyChangeSupport pcs = new PropertyChangeSupport(this);
    private final Object refreshLock = new Object();
    private final Set<File> watched = new HashSet<>();

    private volatile String name;
    private volatile String buildFileName;
    private volatile String mainClass;
    private volatile Integer javaRelease;
    private volatile Map<String, String> directories;
    private volatile Boolean testTakesOptions = Boolean.TRUE;
    private volatile boolean loaded;
    private boolean refreshPending;

    BldModel(BldProject project) {
        this.project = project;
        this.buildFileName = project.buildFileName();
        watch();
        scheduleRefresh();
    }

    /**
     * The project name: the bld {@code name} if known from the model,
     * otherwise the {@code name} property in the build class,
     * otherwise the project folder name.
     */
    String name() {
        String n = name;
        if (n == null) {
            n = buildFileName;
            if (n == null) {
                n = project.getProjectDirectory().getNameExt();
            }
        }
        return n;
    }

    /** The main class, or {@code null} if not known from the model yet. */
    String mainClass() {
        return mainClass;
    }

    /**
     * The Java release (compile target) from the bld build class, or
     * {@code null} if not known from the model yet.
     */
    Integer javaRelease() {
        return javaRelease;
    }

    /**
     * Whether the model has been read from the MCP server at least once.
     * Until then, values from the model (such as {@link #javaRelease()}) may
     * be missing although they are set in the build class.
     */
    boolean loaded() {
        return loaded;
    }

    /**
     * Whether the project's {@code test} command accepts JUnit console
     * launcher options such as {@code --select-class}, from the
     * {@code test} tool's description on the MCP server.
     * <p>
     * Assumed {@code true} until the model has been read: the common
     * templates (app, lib, rife2) use JUnit, and a rejected option fails
     * loudly while an omitted one runs the full suite silently.
     */
    boolean testTakesOptions() {
        Boolean t = testTakesOptions;
        return t == null || t;
    }

    /**
     * The build script source root ({@code src/bld/java}); a fixed convention,
     * the MCP model does not report it.
     */
    FileObject srcBldJava() {
        return project.toFileObject(DIR_SRC_BLD_JAVA);
    }

    /** The main source root. */
    FileObject srcMainJava() {
        return dir(KEY_SRC_MAIN_JAVA, DIR_SRC_MAIN_JAVA);
    }

    /** The test source root. */
    FileObject srcTestJava() {
        return dir(KEY_SRC_TEST_JAVA, DIR_SRC_TEST_JAVA);
    }

    /** The main compile output directory. */
    FileObject buildMain() {
        return dir(KEY_BUILD_MAIN, DIR_BUILD_MAIN);
    }

    /** The test compile output directory. */
    FileObject buildTest() {
        return dir(KEY_BUILD_TEST, DIR_BUILD_TEST);
    }

    private FileObject dir(String key, String defaultRel) {
        Map<String, String> d = directories;
        String p = d != null ? d.get(key) : null;
        if (p == null) {
            p = defaultRel;
        }
        return project.toFileObject(p);
    }

    /**
     * Schedules an asynchronous model refresh from the bld MCP server.
     * Concurrent requests are coalesced into a single refresh.
     */
    void scheduleRefresh() {
        synchronized (refreshLock) {
            if (refreshPending) {
                return;
            }
            refreshPending = true;
            RP.post(this::refresh, 1000);
        }
    }

    private void refresh() {
        try {
            BldMcpClient.McpRead read = BldMcpClient.readProjectModel(project);
            if (read != null && read.model() != null) {
                apply(read);
            } else {
                LOGGER.log(Level.FINE, "bld model for {0} not available", project.getProjectDirectory());
            }
        } catch (Exception ex) {
            LOGGER.log(Level.INFO, "bld model refresh failed for " + project.getProjectDirectory(), ex);
        } finally {
            synchronized (refreshLock) {
                refreshPending = false;
            }
        }
    }

    private void apply(BldMcpClient.McpRead read) {
        JSONObject model = read.model();
        String old = name();
        Integer oldRelease = javaRelease;
        Map<String, String> newDirs = new HashMap<>();
        if (model.get("directories") instanceof JSONObject dirs) { //NOI18N
            for (Object key : dirs.keySet()) {
                if (dirs.get(key) instanceof String s) {
                    newDirs.put((String) key, s);
                }
            }
        }
        this.buildFileName = project.buildFileName();
        this.name = (String) model.get("name");
        this.mainClass = (String) model.get("mainClass");
        this.javaRelease = parseJavaRelease(model.get("javaRelease")); //NOI18N
        this.directories = newDirs;
        this.testTakesOptions = Objects.requireNonNullElse(read.testTakesOptions(), true);
        this.loaded = true;
        watch();
        pcs.firePropertyChange(PROP_MODEL, old, name());
        if (!java.util.Objects.equals(oldRelease, javaRelease)) {
            pcs.firePropertyChange(BldProject.PROP_JAVA_RELEASE, oldRelease, javaRelease);
        }
    }

    /**
     * Parses the {@code javaRelease} value from the MCP model.
     *
     * @param value the raw value (an integer, a number, or a string)
     * @return the release as an integer, or {@code null} if absent or invalid
     */
    static Integer parseJavaRelease(Object value) {
        if (value instanceof Number n) {
            return n.intValue();
        }
        if (value instanceof String s) {
            try {
                return Integer.valueOf(s.strip());
            } catch (NumberFormatException ex) {
                return null;
            }
        }
        return null;
    }

    private void watch() {
        Set<File> want = new HashSet<>();
        addWanted(want, project.getProjectDirectory().getFileObject(BldProject.WRAPPER_NAME));
        addWanted(want, project.buildClassFile());
        synchronized (watched) {
            for (File f : new HashSet<>(watched)) {
                if (!want.contains(f)) {
                    FileUtil.removeFileChangeListener(this, f);
                }
            }
            for (File f : want) {
                if (!watched.contains(f)) {
                    FileUtil.addFileChangeListener(this, f);
                }
            }
            watched.clear();
            watched.addAll(want);
        }
    }

    private static void addWanted(Set<File> want, FileObject fo) {
        if (fo != null) {
            File f = FileUtil.toFile(fo);
            if (f != null) {
                want.add(f);
            }
        }
    }

    /**
     * Re-reads the {@code name} property from the build class (cheap,
     * synchronous) and fires the model property if the effective name
     * changed.
     */
    private void recomputeBuildFileName() {
        String old = name();
        String nf = project.buildFileName();
        if (!java.util.Objects.equals(buildFileName, nf)) {
            buildFileName = nf;
            if (!java.util.Objects.equals(old, name())) {
                pcs.firePropertyChange(PROP_MODEL, old, name());
            }
        }
    }

    public void addPropertyChangeListener(PropertyChangeListener listener) {
        pcs.addPropertyChangeListener(listener);
    }

    public void removePropertyChangeListener(PropertyChangeListener listener) {
        pcs.removePropertyChangeListener(listener);
    }

    // --- FileChangeListener ---

    @Override
    public void fileFolderCreated(FileEvent fe) {
        watch();
        scheduleRefresh();
    }

    @Override
    public void fileDataCreated(FileEvent fe) {
        recomputeBuildFileName();
        scheduleRefresh();
    }

    @Override
    public void fileChanged(FileEvent fe) {
        recomputeBuildFileName();
        scheduleRefresh();
    }

    @Override
    public void fileDeleted(FileEvent fe) {
        recomputeBuildFileName();
        watch();
        scheduleRefresh();
    }

    @Override
    public void fileRenamed(FileRenameEvent fe) {
        recomputeBuildFileName();
        watch();
        scheduleRefresh();
    }

    @Override
    public void fileAttributeChanged(FileAttributeEvent fe) {
        // ignore
    }

}
