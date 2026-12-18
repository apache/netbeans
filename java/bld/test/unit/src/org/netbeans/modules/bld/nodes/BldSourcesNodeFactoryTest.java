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
import java.util.List;
import org.netbeans.api.project.Project;
import org.netbeans.api.project.ProjectManager;
import org.netbeans.api.project.SourceGroup;
import org.netbeans.modules.bld.AbstractBldTestCase;
import org.netbeans.modules.bld.BldProjectFactory;
import org.netbeans.spi.project.ui.PathFinder;
import org.netbeans.spi.project.ui.support.NodeList;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;
import org.openide.nodes.Node;

/**
 * Tests for {@link BldSourcesNodeFactory}: the source package nodes of the
 * bld project tree.
 *
 * @author mbien
 */
public class BldSourcesNodeFactoryTest extends AbstractBldTestCase {

    public BldSourcesNodeFactoryTest(String name) {
        super(name);
    }

    @SuppressWarnings("unchecked")
    private NodeList<SourceGroup> createList() throws Exception {
        FileObject dir = createFixture("nodes");
        Project project = new BldProjectFactory().loadProject(dir, null);
        assertNotNull(project);
        return (NodeList<SourceGroup>) new BldSourcesNodeFactory().createNodes(project);
    }

    public void testKeysOrdered() throws Exception {
        List<SourceGroup> keys = createList().keys();
        assertEquals(3, keys.size());
        assertEquals("main", keys.get(0).getName());
        assertEquals("test", keys.get(1).getName());
        assertEquals("build", keys.get(2).getName());
    }

    public void testNodeNames() throws Exception {
        NodeList<SourceGroup> list = createList();
        List<SourceGroup> keys = list.keys();
        assertEquals("Project Sources", list.node(keys.get(0)).getDisplayName());
        assertEquals("Test Sources", list.node(keys.get(1)).getDisplayName());
        assertEquals("Build", list.node(keys.get(2)).getDisplayName());
    }

    public void testShortDescription() throws Exception {
        NodeList<SourceGroup> list = createList();
        List<SourceGroup> keys = list.keys();
        assertEquals("src/main/java", list.node(keys.getFirst()).getShortDescription());
    }

    public void testFindPath() throws Exception {
        FileObject dir = createFixture("path");
        // The project must be obtained through the ProjectManager (as in the
        // IDE) and not loaded directly: the source group's contains() check,
        // which the package view uses to select the files it displays,
        // compares FileOwnerQuery.getOwner(file) with the group's project by
        // identity, and the owner query resolves to the ProjectManager's
        // cached instance.
        Project project = ProjectManager.getDefault().findProject(dir);
        assertNotNull(project);
        NodeList<SourceGroup> list = (NodeList<SourceGroup>) new BldSourcesNodeFactory().createNodes(project);
        Node mainNode = list.node(list.keys().getFirst());
        PathFinder pf = mainNode.getLookup().lookup(PathFinder.class);
        assertNotNull(pf);
        FileObject fo = FileUtil.toFileObject(new File(getWorkDir(), "path/src/main/java/toyapp/Main.java"));
        assertNotNull(fo);
        Node found = pf.findPath(mainNode, fo);
        assertNotNull(found);
        assertEquals("Main.java", found.getDisplayName());
    }

}
