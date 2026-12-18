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
import java.util.ArrayList;
import java.util.List;
import javax.swing.event.ChangeListener;
import org.netbeans.api.project.ProjectInformation;
import org.netbeans.api.project.SourceGroup;
import org.netbeans.api.project.Sources;
import org.netbeans.spi.project.support.GenericSources;
import org.openide.filesystems.FileAttributeEvent;
import org.openide.filesystems.FileChangeListener;
import org.openide.filesystems.FileEvent;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileRenameEvent;
import org.openide.filesystems.FileUtil;
import org.openide.util.ChangeSupport;

/**
 * The sources of a bld project: the build script sources
 * ({@code src/bld/java}), the main and the test source roots, as reported by
 * the (possibly MCP-enriched) model.
 * <p>
 * The build script sources are a source group of their own: they are
 * compiled against the bld tooling (see {@link BldClassPathProvider}) and do
 * not belong to the project classpath, so they are displayed and indexed separately
 * from the main sources.
 *
 * @author mbien
 */
final class BldSources implements Sources, FileChangeListener {

    /**
     * Source types for Java sources and resources, identical to
     * {@code JavaProjectConstants.SOURCES_TYPE_JAVA} /
     * {@code SOURCES_TYPE_RESOURCES}; kept local so that bld does not need to
     * depend on the {@code org.netbeans.modules.java.project} module.
     */
    private static final String SOURCES_TYPE_JAVA = "java"; // NOI18N
    private static final String SOURCES_TYPE_RESOURCES = "resources"; // NOI18N

    private final BldProject project;
    private final BldModel model;
    private final ChangeSupport cs = new ChangeSupport(this);

    BldSources(BldProject project) {
        this.project = project;
        this.model = project.getModel();
        model.addPropertyChangeListener((PropertyChangeListener) (e) -> {
            cs.fireChange();
        });
        // The set of source groups may change when a folder appears or
        // disappears anywhere in the project (e.g. a new resource root), so
        // the whole project directory is watched.
        File dir = FileUtil.toFile(project.getProjectDirectory());
        if (dir != null) {
            FileUtil.addFileChangeListener(this, dir);
        }
    }

    @Override
    public SourceGroup[] getSourceGroups(String type) {
        List<SourceGroup> ret = new ArrayList<>();
        switch (type) {
            case Sources.TYPE_GENERIC -> {
                // The project directory itself. This is what the "Files" view is built
                // from (inspired by GenericProjectSources in the gradle module).
                ProjectInformation info = project.getLookup().lookup(ProjectInformation.class);
                ret.add(GenericSources.group(
                        project, project.getProjectDirectory(),
                        "generic", //NOI18N
                        info != null ? info.getDisplayName() : project.getProjectDirectory().getName(),
                        null, null)
                );
            }
            case SOURCES_TYPE_JAVA -> {
                addGroup(ret, model.srcBldJava(), "build", "Build"); //NOI18N
                addGroup(ret, model.srcMainJava(), "main", "Project Sources"); //NOI18N
                addGroup(ret, model.srcTestJava(), "test", "Test Sources"); //NOI18N
            }
            case SOURCES_TYPE_RESOURCES -> {
                addGroup(ret, find("src/main/resources"), "main-resources", "Main Resources"); //NOI18N
                addGroup(ret, find("src/test/resources"), "test-resources", "Test Resources"); //NOI18N
            }
            default -> {}
        }
        return ret.toArray(SourceGroup[]::new);
    }

    private FileObject find(String rel) {
        return BldProject.findFile(project.getProjectDirectory(), rel);
    }

    private void addGroup(List<SourceGroup> ret, FileObject fo, String name, String displayName) {
        if (fo == null || !fo.isFolder()) {
            return;
        }
        ret.add(GenericSources.group(project, fo, name, displayName, null, null));
    }

    @Override
    public void addChangeListener(ChangeListener listener) {
        cs.addChangeListener(listener);
    }

    @Override
    public void removeChangeListener(ChangeListener listener) {
        cs.removeChangeListener(listener);
    }

    // --- FileChangeListener ---

    @Override
    public void fileFolderCreated(FileEvent fe) {
        cs.fireChange();
    }

    @Override
    public void fileDataCreated(FileEvent fe) {
        // the set of source roots did not change
    }

    @Override
    public void fileChanged(FileEvent fe) {
        // the set of source roots did not change
    }

    @Override
    public void fileDeleted(FileEvent fe) {
        cs.fireChange();
    }

    @Override
    public void fileRenamed(FileRenameEvent fe) {
        cs.fireChange();
    }

    @Override
    public void fileAttributeChanged(FileAttributeEvent fe) {
        // ignore
    }

}
