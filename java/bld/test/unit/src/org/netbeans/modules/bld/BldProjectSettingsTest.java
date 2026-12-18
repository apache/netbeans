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

import org.netbeans.api.java.platform.JavaPlatform;
import org.netbeans.api.java.platform.JavaPlatformManager;
import org.netbeans.api.project.Project;
import org.openide.filesystems.FileObject;

/**
 * Tests for {@link BldProjectSettings}: the per-project platform selection
 * and the resolution of the active platform.
 *
 * @author mbien
 */
public class BldProjectSettingsTest extends AbstractBldTestCase {

    public BldProjectSettingsTest(String name) {
        super(name);
    }

    public void testNoSelectionUsesDefaultPlatform() throws Exception {
        Project project = createProject("no-selection");
        assertNull(BldProjectSettings.getPlatformId(project));
        assertSame(JavaPlatformManager.getDefault().getDefaultPlatform(),
                BldProjectSettings.getActivePlatform(project));
    }

    public void testSelectedPlatform() throws Exception {
        JavaPlatform foo = new TestPlatforms.TestPlatform("foo");
        TestPlatforms.setInstalledPlatforms(foo);
        Project project = createProject("selected");
        BldProjectSettings.setPlatformId(project, "foo");
        assertEquals("foo", BldProjectSettings.getPlatformId(project));
        assertSame(foo, BldProjectSettings.getActivePlatform(project));
    }

    public void testUnknownSelectionFallsBackToDefault() throws Exception {
        TestPlatforms.setInstalledPlatforms(new TestPlatforms.TestPlatform("foo"));
        Project project = createProject("unknown-selection");
        BldProjectSettings.setPlatformId(project, "gone");
        assertSame(JavaPlatformManager.getDefault().getDefaultPlatform(),
                BldProjectSettings.getActivePlatform(project));
    }

    public void testDefaultSelectionNotStored() throws Exception {
        Project project = createProject("default-selection");
        String defaultId = BldProjectSettings.platformId(JavaPlatformManager.getDefault().getDefaultPlatform());
        assertNotNull(defaultId);
        assertNull(BldProjectSettings.getPlatformId(project));
        BldProjectSettings.setPlatformId(project, defaultId);
        assertNull(BldProjectSettings.getPlatformId(project));
        BldProjectSettings.setPlatformId(project, "foo");
        assertEquals("foo", BldProjectSettings.getPlatformId(project));
        BldProjectSettings.setPlatformId(project, null);
        assertNull(BldProjectSettings.getPlatformId(project));
    }

    private Project createProject(String dirName) throws Exception {
        FileObject dir = createFixture(dirName);
        Project project = new BldProjectFactory().loadProject(dir, null);
        assertNotNull(project);
        return project;
    }

}
