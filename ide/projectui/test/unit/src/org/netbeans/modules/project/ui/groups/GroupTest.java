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
package org.netbeans.modules.project.ui.groups;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import org.netbeans.api.project.Project;
import org.netbeans.api.project.ProjectManager;
import org.netbeans.api.project.ui.OpenProjects;
import org.netbeans.junit.MockServices;
import org.netbeans.junit.NbTestCase;
import org.netbeans.modules.project.ui.actions.TestSupport;
import org.netbeans.spi.project.SubprojectProvider;
import org.openide.filesystems.FileUtil;
import org.openide.util.lookup.Lookups;

public class GroupTest extends NbTestCase {
    public GroupTest(String name) {
        super(name);
    }

    @Override
    protected void setUp() throws Exception {
        clearWorkDir();
        MockServices.setServices(TestSupport.TestProjectFactory.class);
        Group.setActiveGroup(null, false);
        assertEquals("No group is active", null, OpenProjects.getDefault().getActiveProjectGroup());
    }

    public void testSwitchingToAgroup() {
        var g = AdHocGroup.create("adHoc1", false);
        Group.setActiveGroup(g, true);
        var active = OpenProjects.getDefault().getActiveProjectGroup().getName();
        assertEquals("Group was switched", g.getName(), active);
    }

    public void testSwitchingBackToNoGroupClearsOpenedProjects() throws Exception {
        var root = FileUtil.toFileObject(getWorkDir());
        var fo1 =  TestSupport.createTestProject(root, "prj1");
        var prj1 = ProjectManager.getDefault().findProject(fo1);
        var fo2 =  TestSupport.createTestProject(root, "prj2");
        var prj2 = ProjectManager.getDefault().findProject(fo2);

        OpenProjects.getDefault().open(new Project[] { prj1, prj2 }, false);

        var twoOrig = OpenProjects.getDefault().openProjects().get();
        assertEquals(2, twoOrig.length);
        assertEquals("1st", twoOrig[0], prj1);
        assertEquals("2nd", twoOrig[1], prj2);

        var g = AdHocGroup.create("empty", false);
        Group.setActiveGroup(g, true);
        var none = OpenProjects.getDefault().openProjects().get();
        assertEquals("Now there are no projects open", 0, none.length);

        Group.setActiveGroup(null, false);
        var backToNoGroup = OpenProjects.getDefault().openProjects().get();
        assertEquals("Fresh empty group is opened", 0, backToNoGroup.length);
    }

    public void testDirectoryGroupFindsJustRootProjects() throws Exception {
        var root = FileUtil.toFileObject(getWorkDir());
        var fo1 =  TestSupport.createTestProject(root, "prj1");
        var prj1 = ProjectManager.getDefault().findProject(fo1);
        var fo2 =  TestSupport.createTestProject(root, "prj2");
        var prj2 = ProjectManager.getDefault().findProject(fo2);
        var foNested = TestSupport.createTestProject(prj1.getProjectDirectory(), "nested1");
        var prjNested = ProjectManager.getDefault().findProject(foNested);

        var g = DirectoryGroup.create("Find just two", root);

        var result = new HashSet<Project>();
        g.findProjects(result, null, 0, 0);


        assertTrue("There is prj1 in " + result, result.contains(prj1));
        assertTrue("There is prj2 in " + result, result.contains(prj2));
        assertFalse("There is no nested1 in " + result, result.contains(prjNested));
        assertEquals("Exactly two projects found", 2, result.size());
        assertEquals("Also getProjects() return just two", 2, g.getProjects().size());
    }

    public void testDirectoryGroupGetProjectsIncludesSubprojects() throws Exception {
        var root = FileUtil.toFileObject(getWorkDir());
        var fo1 =  TestSupport.createTestProject(root, "prj1");
        var prj1 = ProjectManager.getDefault().findProject(fo1);
        var fo2 =  TestSupport.createTestProject(root, "prj2");
        var prj2 = ProjectManager.getDefault().findProject(fo2);
        var foNested = TestSupport.createTestProject(prj1.getProjectDirectory(), "nested1");
        var prjNested = ProjectManager.getDefault().findProject(foNested);

        // this time prjNested is delared as a subproject
        ((TestSupport.TestProject)prj2).setLookup(Lookups.fixed(new MockSubprojectsProvider(prjNested)));

        var g = DirectoryGroup.create("Find just two", root);

        Set<Project> result = g.getProjects();

        assertTrue("There is prj1 in " + result, result.contains(prj1));
        assertTrue("There is prj2 in " + result, result.contains(prj2));
        assertEquals("getProjects computes whole closure", 3, result.size());
        assertTrue("There is nested1 in " + result, result.contains(prjNested));
    }

    private static class MockSubprojectsProvider implements SubprojectProvider {
        private final Project p;

        public MockSubprojectsProvider(final Project project) {
            p = project;
        }

        public Set<Project> getSubprojects() {
            return Collections.singleton(p);
        }

        public void removeChangeListener(javax.swing.event.ChangeListener changeListener) {
        }

        public void addChangeListener(javax.swing.event.ChangeListener changeListener) {
        }
    }

}
