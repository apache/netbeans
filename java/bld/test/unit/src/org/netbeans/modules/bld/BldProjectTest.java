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
import java.util.List;
import org.netbeans.api.project.ProjectInformation;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;

/**
 * Tests for {@link BldProject}: wrapper parsing, display name and the
 * bld CLI command line.
 *
 * @author mbien
 */
public class BldProjectTest extends AbstractBldTestCase {

    public BldProjectTest(String name) {
        super(name);
    }

    public void testParseBuildClass() throws Exception {
        FileObject fo = createFixture("parse");
        assertEquals(BUILD_CLASS, BldProject.parseBuildClass(fo));
    }

    public void testParseBuildClassMissingWrapper() throws Exception {
        File dir = new File(getWorkDir(), "no-wrapper");
        assertTrue(dir.mkdirs());
        assertNull(BldProject.parseBuildClass(FileUtil.toFileObject(dir)));
    }

    public void testBuildClass() throws Exception {
        FileObject fo = createFixture("class");
        BldProject p = new BldProject(fo);
        assertEquals(BUILD_CLASS, p.buildClass());
        FileObject buildFile = p.buildClassFile();
        assertNotNull(buildFile);
        assertEquals("src/bld/java/toyapp/Build.java", //NOI18N
                FileUtil.getRelativePath(fo, buildFile));
    }

    public void testBuildFileName() throws Exception {
        FileObject fo = createFixture("name");
        BldProject p = new BldProject(fo);
        assertEquals("toy", p.buildFileName());
    }

    public void testDisplayName() throws Exception {
        FileObject fo = createFixture("display");
        BldProject p = new BldProject(fo);
        ProjectInformation info = p.getLookup().lookup(ProjectInformation.class);
        assertNotNull(info);
        // the model has not been enriched from the MCP server yet in the test
        assertEquals("toy", info.getDisplayName());
    }

    public void testBldCommand() throws Exception {
        FileObject fo = createFixture("command");
        BldProject p = new BldProject(fo);
        File root = FileUtil.toFile(fo);
        List<String> cmd = p.bldCommand("build", "test");
        assertEquals(System.getProperty("java.home") + File.separator + "bin" + File.separator + "java", //NOI18N
                cmd.get(0));
        assertEquals("-jar", cmd.get(1));
        assertEquals(new File(root, "lib/bld/bld-wrapper.jar").getAbsolutePath(), cmd.get(2));
        assertEquals(new File(root, "bld").getAbsolutePath(), cmd.get(3));
        assertEquals("--build", cmd.get(4));
        assertEquals(BUILD_CLASS, cmd.get(5));
        assertEquals("build", cmd.get(6));
        assertEquals("test", cmd.get(7));
    }

}
