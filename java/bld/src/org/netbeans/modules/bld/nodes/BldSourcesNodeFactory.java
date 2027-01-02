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

package org.netbeans.modules.bld.nodes;

import java.io.File;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import javax.swing.event.ChangeEvent;
import javax.swing.event.ChangeListener;
import org.netbeans.api.project.Project;
import org.netbeans.api.project.ProjectUtils;
import org.netbeans.api.project.SourceGroup;
import org.netbeans.api.project.Sources;
import org.netbeans.modules.bld.BldProject;
import org.netbeans.spi.java.project.support.ui.PackageView;
import org.netbeans.spi.project.ui.support.NodeFactory;
import org.netbeans.spi.project.ui.support.NodeList;
import org.openide.filesystems.FileUtil;
import org.openide.nodes.Node;
import org.openide.util.ChangeSupport;
import org.openide.util.RequestProcessor;

/**
 * The source nodes of the bld project tree: the main and the test sources
 * as package views, and the build sources ({@code src/bld/java}) shown
 * separately, analogous to how Maven displays its {@code pom.xml}.
 * <p>
 * The package view is provided by {@link org.netbeans.modules.java.project.ui}.
 *
 * @author mbien
 */
@NodeFactory.Registration(projectType = BldProject.PROJECT_TYPE, position = 100)
public final class BldSourcesNodeFactory implements NodeFactory {

    private static final RequestProcessor RP = new RequestProcessor(BldSourcesNodeFactory.class);

    @Override
    public NodeList<?> createNodes(Project project) {
        return new NList(project);
    }

    private static final class NList implements NodeList<SourceGroup>, ChangeListener {

        private final Project project;
        // The source must be this NodeList instance: NodeFactorySupport's
        // composite children cast the ChangeEvent source back to NodeList.
        private final ChangeSupport cs = new ChangeSupport(this);

        private NList(Project project) {
            this.project = project;
        }

        @Override
        public List<SourceGroup> keys() {
            Sources sources = ProjectUtils.getSources(project);
            List<SourceGroup> groups = Arrays.asList(sources.getSourceGroups("java")); //NOI18N
            groups.sort(Comparator.comparingInt(NList::rank));
            return groups;
        }

        /**
         * Main and test sources first, the build sources last: the build
         * files play the role of the Maven {@code pom.xml} and are displayed
         * separately at the end of the tree.
         */
        private static int rank(SourceGroup group) {
            return switch (group.getName()) {
                case "main" -> 0; //NOI18N
                case "test" -> 1; //NOI18N
                case "build" -> 2; //NOI18N
                default -> 3;
            };
        }

        @Override
        public Node node(SourceGroup group) {
            Node node = PackageView.createPackageView(group);
            File projectDir = FileUtil.toFile(project.getProjectDirectory());
            File groupDir = FileUtil.toFile(group.getRootFolder());
            if (projectDir != null && groupDir != null) {
                node.setShortDescription(projectDir.toPath().relativize(groupDir.toPath()).toString());
            }
            return node;
        }

        @Override
        public void addChangeListener(ChangeListener l) {
            cs.addChangeListener(l);
        }

        @Override
        public void removeChangeListener(ChangeListener l) {
            cs.removeChangeListener(l);
        }

        @Override
        public void addNotify() {
            ProjectUtils.getSources(project).addChangeListener(this);
        }

        @Override
        public void removeNotify() {
            ProjectUtils.getSources(project).removeChangeListener(this);
        }

        @Override
        public void stateChanged(ChangeEvent e) {
            // break the stack trace chain to prevent deadlocks (#167372)
            RP.post(cs::fireChange);
        }

    }

}
