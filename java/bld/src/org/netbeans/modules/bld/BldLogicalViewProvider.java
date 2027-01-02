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
import javax.swing.Action;
import org.netbeans.api.project.ProjectInformation;
import org.netbeans.api.project.ProjectUtils;
import org.netbeans.spi.project.ui.LogicalViewProvider;
import org.netbeans.spi.project.ui.PathFinder;
import org.netbeans.spi.project.ui.support.CommonProjectActions;
import org.netbeans.spi.project.ui.support.NodeFactorySupport;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;
import org.openide.loaders.DataFolder;
import org.openide.nodes.AbstractNode;
import org.openide.nodes.Node;
import org.openide.util.NbBundle;
import org.openide.util.lookup.Lookups;

/**
 * The logical view of a bld project. The root node's children are composed
 * from {@link org.netbeans.spi.project.ui.support.NodeFactory} instances
 * registered under {@code Projects/org-netbeans-modules-bld/Nodes}.
 * 
 * The source package nodes ("Project Sources", "Test Sources", "Build") are
 * contributed by {@link nodes.BldSourcesNodeFactory}.
 *
 * @author mbien
 */
final class BldLogicalViewProvider implements LogicalViewProvider {

    private final BldProject project;

    BldLogicalViewProvider(BldProject project) {
        this.project = project;
    }

    @Override
    public Node createLogicalView() {
        FileObject dir = project.getProjectDirectory();
        if (!dir.isValid()) {
            return Node.EMPTY;
        }
        DataFolder rootFolder = DataFolder.findFolder(dir);
        if (rootFolder == null) {
            return Node.EMPTY;
        }
        return new BldRootNode(rootFolder);
    }

    @Override
    public Node findPath(Node root, Object target) {
        if (!(target instanceof FileObject)) {
            return null;
        }
        for (Node child : root.getChildren().getNodes(true)) {
            PathFinder pf = child.getLookup().lookup(PathFinder.class);
            if (pf != null) {
                Node result = pf.findPath(child, target);
                if (result != null) {
                    return result;
                }
            }
        }
        return null;
    }

    @NbBundle.Messages({
        "# {0} - label",
        "# {1} - project directory",
        "TXT_ProjectRoot=<html><i>{0}</i><b> {1}</b>"
    })
    private final class BldRootNode extends AbstractNode {

        BldRootNode(DataFolder rootFolder) {
            super(
                NodeFactorySupport.createCompositeChildren(project, "Projects/" + BldProject.PROJECT_TYPE + "/Nodes"), //NOI18N
                Lookups.fixed(project, rootFolder, rootFolder.getPrimaryFile())
            );
            ProjectInformation info = ProjectUtils.getInformation(project);
            info.addPropertyChangeListener(event -> {
                String prop = event.getPropertyName();
                if (null != prop) {
                    switch (prop) {
                        case ProjectInformation.PROP_NAME -> fireNameChange(null, getName());
                        case ProjectInformation.PROP_DISPLAY_NAME -> fireDisplayNameChange(null, getDisplayName());
                        case ProjectInformation.PROP_ICON -> {
                            fireIconChange();
                            fireOpenedIconChange();
                        }
                        default -> {}
                    }
                }
            });
        }

        @Override
        public String getName() {
            return ProjectUtils.getInformation(project).getName();
        }

        @Override
        public String getDisplayName() {
            return ProjectUtils.getInformation(project).getDisplayName();
        }

        @Override
        public Image getIcon(int type) {
            return BldProject.getIconImage(type);
        }

        @Override
        public Image getOpenedIcon(int type) {
            return BldProject.getIconImage(type);
        }

        @Override
        public Action[] getActions(boolean context) {
            return CommonProjectActions.forType(BldProject.PROJECT_TYPE);
        }

        @Override
        public String getShortDescription() {
            return Bundle.TXT_ProjectRoot("Location:", FileUtil.getFileDisplayName(project.getProjectDirectory()));
        }

    }

}
