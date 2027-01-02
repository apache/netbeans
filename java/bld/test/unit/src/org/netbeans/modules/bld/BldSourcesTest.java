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

import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.netbeans.api.project.SourceGroup;
import org.netbeans.api.project.Sources;
import org.netbeans.api.project.ProjectUtils;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;

/**
 * Tests for {@link BldSources}: the source groups of a bld project.
 *
 * @author mbien
 */
public class BldSourcesTest extends AbstractBldTestCase {

    public BldSourcesTest(String name) {
        super(name);
    }

    private BldProject project() throws Exception {
        FileObject fo = createFixture("sources");
        BldProject p = new BldProject(fo);
        assertNotNull(p);
        return p;
    }

    private static Map<String, SourceGroup> byName(SourceGroup[] groups) {
        return java.util.Arrays.stream(groups)
                .collect(Collectors.toMap(SourceGroup::getName, Function.identity()));
    }

    public void testGenericGroup() throws Exception {
        BldProject p = project();
        Sources s = ProjectUtils.getSources(p);
        SourceGroup[] groups = s.getSourceGroups(Sources.TYPE_GENERIC);
        assertEquals(1, groups.length);
        assertEquals("generic", groups[0].getName()); //NOI18N
        assertSame(p.getProjectDirectory(), groups[0].getRootFolder());
    }

    public void testJavaGroups() throws Exception {
        BldProject p = project();
        Sources s = ProjectUtils.getSources(p);
        Map<String, SourceGroup> groups = byName(s.getSourceGroups("java")); //NOI18N
        assertEquals(3, groups.size());
        assertRoot(p, groups, "build", "src/bld/java"); //NOI18N
        assertRoot(p, groups, "main", "src/main/java"); //NOI18N
        assertRoot(p, groups, "test", "src/test/java"); //NOI18N
    }

    public void testResourcesGroups() throws Exception {
        BldProject p = project();
        Sources s = ProjectUtils.getSources(p);
        // the fixture has no resource roots yet
        assertEquals(0, s.getSourceGroups("resources").length); //NOI18N
    }

    public void testUnknownType() throws Exception {
        BldProject p = project();
        Sources s = ProjectUtils.getSources(p);
        assertEquals(0, s.getSourceGroups("something").length); //NOI18N
    }

    private static void assertRoot(BldProject p, Map<String, SourceGroup> groups, String name, String rel) {
        SourceGroup g = groups.get(name);
        assertNotNull(name, g);
        assertEquals(rel, FileUtil.getRelativePath(p.getProjectDirectory(), g.getRootFolder()));
    }

}
