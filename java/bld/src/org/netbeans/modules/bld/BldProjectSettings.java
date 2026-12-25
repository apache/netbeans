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
import java.util.Map;
import java.util.prefs.Preferences;
import org.netbeans.api.java.platform.JavaPlatform;
import org.netbeans.api.java.platform.JavaPlatformManager;
import org.netbeans.api.project.Project;
import org.netbeans.api.project.ProjectUtils;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;

/**
 * Access to the per-project bld settings.
 * <p>
 * The settings are stored in the project's <em>private</em> auxiliary
 * configuration (a file attribute on the project directory), so they do not
 * appear in the Files view and are not committed with the project. Currently
 * the settings hold a single choice: the Java platform used to build and run
 * the project, identified by the platform's {@code platform.ant.name}.
 *
 * @author mbien
 */
public final class BldProjectSettings {

    /** The {@link JavaPlatform} property holding the platform's Ant name. */
    private static final String PROP_ANT_NAME = "platform.ant.name"; //NOI18N
    private static final String KEY_PLATFORM_ID = "platform.id"; //NOI18N

    private BldProjectSettings() {
    }

    /**
     * The ID (the {@code platform.ant.name}) of the platform selected for
     * the project.
     *
     * @return the platform ID, or {@code null} if the project uses the
     * default platform
     */
    public static String getPlatformId(Project project) {
        Preferences prefs = preferences(project);
        return prefs == null ? null : prefs.get(KEY_PLATFORM_ID, null);
    }

    /**
     * Sets the ID of the platform selected for the project.
     *
     * @param id the platform ID, or {@code null} (or the ID of the default
     * platform) to select the default platform
     */
    public static void setPlatformId(Project project, String id) {
        Preferences prefs = preferences(project);
        if (prefs == null) {
            return;
        }
        if (id == null || defaultPlatformId().equals(id)) {
            if (getPlatformId(project) != null) {
                prefs.remove(KEY_PLATFORM_ID);
            }
        } else {
            prefs.put(KEY_PLATFORM_ID, id);
        }
    }

    /**
     * The platform to build and run the project with: the one selected for
     * the project, if still installed, otherwise the default platform (the
     * JDK the IDE runs on).
     *
     * @param project the project
     * @return the active platform, never null
     */
    public static JavaPlatform getActivePlatform(Project project) {
        JavaPlatformManager manager = JavaPlatformManager.getDefault();
        String id = getPlatformId(project);
        if (id != null) {
            for (JavaPlatform platform : manager.getInstalledPlatforms()) {
                if (id.equals(platformId(platform))) {
                    return platform;
                }
            }
        }
        return manager.getDefaultPlatform();
    }

    /**
     * The ID (the {@code platform.ant.name}) of the given platform.
     *
     * @param platform the platform, may be {@code null}
     * @return the platform ID, or {@code null} if the platform has no
     * {@code platform.ant.name}
     */
    public static String platformId(JavaPlatform platform) {
        if (platform == null) {
            return null;
        }
        Map<String, String> properties = platform.getProperties();
        String name = properties.get(PROP_ANT_NAME);
        return name != null && !name.isEmpty() ? name : null; //NOI18N
    }

    /**
     * The home directory (the first install folder) of the given platform.
     *
     * @param platform the platform, may be {@code null}
     * @return the JDK home, or {@code null} if the platform has no install
     * folder mapped to the local file system
     */
    public static File getHomeDir(JavaPlatform platform) {
        if (platform == null) {
            return null;
        }
        for (FileObject folder : platform.getInstallFolders()) {
            File file = FileUtil.toFile(folder);
            if (file != null) {
                return file;
            }
        }
        return null;
    }

    private static String defaultPlatformId() {
        String id = platformId(JavaPlatformManager.getDefault().getDefaultPlatform());
        return id != null ? id : "default_platform"; //NOI18N
    }

    private static Preferences preferences(Project project) {
        // private (not shared): stored as a file attribute on the project
        // directory, invisible in the Files view
        return ProjectUtils.getPreferences(project, BldProject.class, false);
    }

}
