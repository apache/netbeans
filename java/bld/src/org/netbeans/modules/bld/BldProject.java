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

import java.awt.Image;
import java.beans.BeanInfo;
import java.beans.PropertyChangeListener;
import java.beans.PropertyChangeSupport;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.swing.Icon;
import org.netbeans.api.java.platform.JavaPlatform;
import org.netbeans.api.project.Project;
import org.netbeans.api.project.ProjectInformation;
import org.netbeans.spi.project.support.LookupProviderSupport;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;
import org.openide.util.ImageUtilities;
import org.openide.util.Lookup;
import org.openide.util.lookup.Lookups;

/**
 * A project built with
 * <a href="https://rife.io/bld/">bld</a>.
 * <p>
 * A bld project is a directory containing a {@code bld} wrapper script and
 * the wrapper library under {@code lib/bld/}. The build logic lives in a Java
 * build class (referenced from the wrapper via {@code --build <FQCN>}),
 * conventionally located in {@code src/bld/java/}.
 * <p>
 * The static structure (source folders, output folders, classpath) is
 * derived from the conventional bld layout; an
 * {@link org.netbeans.modules.bld.BldModel async model refresh} via the bld
 * MCP server may override the defaults with the authoritative configuration.
 *
 * @author mbien
 */
public final class BldProject implements Project {

    private static final String ICON_BASE = "org/netbeans/modules/bld/resources/bld-project"; //NOI18N

    /** Project type ID; also the folder name under {@code Projects} in layer.xml. */
    public static final String PROJECT_TYPE = "org-netbeans-modules-bld";

    /** Name of the bld wrapper script in the project root. */
    public static final String WRAPPER_NAME = "bld"; //NOI18N

    /** Relative path of the file marking a directory as a bld project. */
    public static final String WRAPPER_MARKER_REL = "lib/bld/bld-wrapper.properties"; //NOI18N

    /** Relative path of the wrapper jar. */
    public static final String WRAPPER_JAR_REL = "lib/bld/bld-wrapper.jar"; //NOI18N

    /**
     * Property fired when the (asynchronously refreshed) model changes the
     * Java release (compile target) known from the bld build class. The new
     * value is an {@link Integer} or {@code null}.
     */
    public static final String PROP_JAVA_RELEASE = "javaRelease"; //NOI18N

    /**
     * Property fired when the (asynchronously refreshed) model has been
     * loaded from the bld MCP server (at least once).
     */
    public static final String PROP_MODEL = "model"; //NOI18N

    private static final Logger LOGGER = Logger.getLogger(BldProject.class.getName());

    private static final Pattern BUILD_CLASS = Pattern.compile("--build\\s+(\\S+)"); //NOI18N
    private static final Pattern NAME_PROP = Pattern.compile("\\bname\\s*=\\s*\"([^\"]+)\""); //NOI18N

    private final FileObject projectDir;
    private final BldModel model;
    private final Lookup lookup;
    private final PropertyChangeSupport pcs = new PropertyChangeSupport(this);

    BldProject(FileObject projectDir) {
        this.projectDir = projectDir;
        this.model = new BldModel(this);
        Lookup base = Lookups.fixed(
                new ProjectInformationImpl(this),
                new BldSources(this),
                new BldClassPathProvider(this),
                new BldActionProvider(this),
                new BldLogicalViewProvider(this),
                new BldProjectOpenedHook(this),
                this);
        this.lookup = LookupProviderSupport.createCompositeLookup(base, "Projects/" + PROJECT_TYPE + "/Lookup");
        model.addPropertyChangeListener(e -> {
            if (PROP_JAVA_RELEASE.equals(e.getPropertyName())) {
                pcs.firePropertyChange(PROP_JAVA_RELEASE, e.getOldValue(), e.getNewValue());
            } else if (PROP_MODEL.equals(e.getPropertyName())) {
                pcs.firePropertyChange(PROP_MODEL, e.getOldValue(), e.getNewValue());
            }
        });
    }

    @Override
    public FileObject getProjectDirectory() {
        return projectDir;
    }

    @Override
    public Lookup getLookup() {
        return lookup;
    }

    /** The (possibly asynchronously enriched) project model. */
    BldModel getModel() {
        return model;
    }

    /**
     * The Java release (compile target) of the project as configured in the
     * bld build class, or {@code null} if not known from the model yet.
     * <p>
     * Changes are announced by a {@link #PROP_JAVA_RELEASE} property change
     * on this project.
     *
     * @return the release, or {@code null}
     */
    public Integer javaRelease() {
        return model.javaRelease();
    }

    /**
     * Whether the model has been loaded from the bld MCP server at least
     * once.
     * <p>
     * Until the first load completes, values read from the model (such as
     * {@link #javaRelease()}) may be missing although they are set in the
     * build class. The first load is announced by a {@link #PROP_MODEL}
     * property change on this project.
     *
     * @return whether the model has been loaded at least once
     */
    public boolean modelLoaded() {
        return model.loaded();
    }

    /**
     * The Java platform the project is built and run with: the one selected
     * in the project properties, or the default platform (the JDK the IDE
     * runs on) if none was selected.
     *
     * @return the active platform, never null
     */
    public JavaPlatform activePlatform() {
        return BldProjectSettings.getActivePlatform(this);
    }

    /**
     * Adds a listener for the project's property changes (currently
     * {@link #PROP_JAVA_RELEASE}).
     *
     * @param l the listener
     */
    public void addPropertyChangeListener(PropertyChangeListener l) {
        pcs.addPropertyChangeListener(l);
    }

    /**
     * Removes a listener previously added with
     * {@link #addPropertyChangeListener}.
     *
     * @param l the listener
     */
    public void removePropertyChangeListener(PropertyChangeListener l) {
        pcs.removePropertyChangeListener(l);
    }

    /**
     * A bld project is a directory containing the bld wrapper: a {@code bld}
     * script and {@code lib/bld/bld-wrapper.properties}.
     */
    public static boolean isBldProject(FileObject dir) {
        return dir != null
                && findFile(dir, WRAPPER_MARKER_REL) != null
                && findFile(dir, WRAPPER_NAME) != null;
    }

    public static Icon getIcon() {
        return ImageUtilities.loadImageIcon(ICON_BASE + ".png", false); //NOI18N
    }

    static Image getIconImage(int type) {
        boolean large = type == BeanInfo.ICON_COLOR_32x32 || type == BeanInfo.ICON_MONO_32x32;
        if (large) {
            Image img = ImageUtilities.loadImage(ICON_BASE + "32.png", false); //NOI18N
            if (img != null) {
                return img;
            }
        }
        return ImageUtilities.loadImage(ICON_BASE + ".png", false); //NOI18N
    }

    /**
     * Resolves a slash-separated relative path below a FileObject.
     *
     * @return the FileObject or {@code null} if the path does not exist
     */
    public static FileObject findFile(FileObject dir, String relPath) {
        return dir.getFileObject(relPath);
    }

    /**
     * Resolves a relative (or absolute) path to a FileObject.
     *
     * @return the FileObject or {@code null} if the path does not exist
     */
    FileObject toFileObject(String path) {
        File base = FileUtil.toFile(projectDir);
        if (base == null) {
            return null;
        }
        File target = new File(path).isAbsolute() ? new File(path) : new File(base, path);
        return FileUtil.toFileObject(target);
    }

    /**
     * Parses the FQCN of the build class from the {@code bld} wrapper script.
     *
     * @return the build class FQCN or {@code null} if the wrapper cannot be read or parsed
     */
    static String parseBuildClass(FileObject dir) {
        FileObject wrapper = dir.getFileObject(WRAPPER_NAME);
        if (wrapper == null) {
            return null;
        }
        try (var in = wrapper.getInputStream()) {
            String content = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            Matcher m = BUILD_CLASS.matcher(content);
            if (m.find()) {
                return m.group(1);
            }
        } catch (IOException ex) {
            LOGGER.log(Level.FINE, "Cannot read bld wrapper", ex);
        }
        return null;
    }

    /** The build class FQCN, or {@code null} if unknown. */
    String buildClass() {
        return parseBuildClass(projectDir);
    }

    /** The build class source file, or {@code null}. */
    FileObject buildClassFile() {
        String fqcn = buildClass();
        if (fqcn == null) {
            return null;
        }
        return findFile(projectDir, "src/bld/java/" + fqcn.replace('.', '/') + ".java"); //NOI18N
    }

    /**
     * The {@code name} property set in the build class
     * ({@code name = "..." }), or {@code null}.
     */
    String buildFileName() {
        FileObject f = buildClassFile();
        if (f == null) {
            return null;
        }
        try (InputStream in = f.getInputStream()) {
            String content = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            Matcher m = NAME_PROP.matcher(content);
            if (m.find()) {
                return m.group(1);
            }
        } catch (IOException ex) {
            LOGGER.log(Level.FINE, "Cannot read build file", ex);
        }
        return null;
    }

    /**
     * Builds the command line for invoking the bld CLI:
     * {@code <project java> -jar lib/bld/bld-wrapper.jar <wrapper> --build <FQCN> <args...>}
     * <p>
     * The wrapper forks the bld process with the very JVM it was started in,
     * so the Java selected for the project (default: the one the IDE runs on)
     * is the project's build JDK.
     */
    List<String> bldCommand(String... args) {
        File root = FileUtil.toFile(projectDir);
        File javaHome = BldProjectSettings.getHomeDir(activePlatform());
        if (javaHome == null) {
            javaHome = new File(System.getProperty("java.home")); //NOI18N
        }
        String javaExe = javaHome.getPath() + File.separator + "bin" //NOI18N
                + File.separator + (File.pathSeparatorChar == ';' ? "java.exe" : "java"); //NOI18N
        List<String> cmd = new ArrayList<>();
        cmd.add(javaExe);
        cmd.add("-jar"); //NOI18N
        cmd.add(new File(root, WRAPPER_JAR_REL).getAbsolutePath());
        cmd.add(new File(root, WRAPPER_NAME).getAbsolutePath());
        String fqcn = buildClass();
        if (fqcn != null) {
            cmd.add("--build"); //NOI18N
            cmd.add(fqcn);
        }
        cmd.addAll(List.of(args));
        return cmd;
    }

    /**
     * Project information. The display name comes from the (asynchronously
     * refreshed) model: the bld {@code name} if known, otherwise the
     * {@code name} property in the build class, otherwise the folder name.
     */
    static final class ProjectInformationImpl implements ProjectInformation {

        private final BldProject project;
        private final PropertyChangeSupport pcs = new PropertyChangeSupport(this);
        private final PropertyChangeListener modelListener = (e) -> {
            if (BldModel.PROP_MODEL.equals(e.getPropertyName())) {
                pcs.firePropertyChange(PROP_NAME, null, getName());
                pcs.firePropertyChange(PROP_DISPLAY_NAME, null, getDisplayName());
            }
        };

        ProjectInformationImpl(BldProject project) {
            this.project = project;
            project.getModel().addPropertyChangeListener(modelListener);
        }

        @Override
        public String getName() {
            return getDisplayName();
        }

        @Override
        public String getDisplayName() {
            return project.getModel().name();
        }

        @Override
        public Icon getIcon() {
            return BldProject.getIcon();
        }

        @Override
        public Project getProject() {
            return project;
        }

        @Override
        public void addPropertyChangeListener(PropertyChangeListener listener) {
            pcs.addPropertyChangeListener(listener);
        }

        @Override
        public void removePropertyChangeListener(PropertyChangeListener listener) {
            pcs.removePropertyChangeListener(listener);
        }

    }

}
