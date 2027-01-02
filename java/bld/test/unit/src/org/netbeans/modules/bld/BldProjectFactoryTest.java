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
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import org.netbeans.api.project.Project;
import org.netbeans.api.project.ProjectManager;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;

/**
 * Tests for {@link BldProjectFactory} project detection.
 *
 * @author mbien
 */
public class BldProjectFactoryTest extends AbstractBldTestCase {

    private final BldProjectFactory factory = new BldProjectFactory();

    public BldProjectFactoryTest(String name) {
        super(name);
    }

    public void testNull() throws Exception {
        assertFalse(factory.isProject(null));
        assertNull(factory.isProject2(null));
    }

    public void testNonProject() throws Exception {
        File dir = new File(getWorkDir(), "plain");
        assertTrue(dir.mkdirs());
        FileObject fo = FileUtil.toFileObject(dir);
        assertFalse(factory.isProject(fo));
        assertNull(factory.isProject2(fo));
    }

    public void testOnlyScript() throws Exception {
        File dir = new File(getWorkDir(), "script-only");
        assertTrue(dir.mkdirs());
        File wrapper = new File(dir, "bld");
        Files.write(wrapper.toPath(), "--build toyapp.Build\n".getBytes(StandardCharsets.UTF_8));
        FileObject fo = FileUtil.toFileObject(dir);
        assertFalse(factory.isProject(fo));
    }

    public void testOnlyMarker() throws Exception {
        File dir = new File(getWorkDir(), "marker-only");
        File marker = new File(dir, "lib/bld/bld-wrapper.properties");
        Files.createDirectories(marker.getParentFile().toPath());
        assertTrue(marker.createNewFile());
        FileObject fo = FileUtil.toFileObject(dir);
        assertFalse(factory.isProject(fo));
    }

    public void testBldProject() throws Exception {
        FileObject fo = createFixture("full");
        assertTrue(factory.isProject(fo));
        ProjectManager.Result result = factory.isProject2(fo);
        assertNotNull(result);
        assertEquals(BldProject.PROJECT_TYPE, result.getProjectType());
        assertNotNull(result.getIcon());
    }

    public void testLoadProject() throws Exception {
        FileObject fo = createFixture("load");
        Project p = factory.loadProject(fo, null);
        assertNotNull(p);
        assertTrue(p instanceof BldProject);
        assertSame(fo, p.getProjectDirectory());
    }

    public void testLoadNonProject() throws Exception {
        File dir = new File(getWorkDir(), "not-a-project");
        assertTrue(dir.mkdirs());
        assertNull(factory.loadProject(FileUtil.toFileObject(dir), null));
    }

}
