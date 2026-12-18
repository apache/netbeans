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

import org.netbeans.api.java.queries.SourceLevelQuery;
import org.netbeans.api.project.Project;
import org.netbeans.api.project.ProjectManager;
import org.netbeans.spi.java.queries.SourceLevelQueryImplementation2;
import org.openide.filesystems.FileObject;
import org.openide.util.Lookup;
import org.openide.util.lookup.Lookups;

/**
 * Tests for the source level contributed to the lookup of a bld project by
 * {@link BldLookupProviders}.
 *
 * @author mbien
 */
public class BldSourceLevelTest extends AbstractBldTestCase {

    public BldSourceLevelTest(String name) {
        super(name);
    }

    public void testSourceLevelContributedToLookup() throws Exception {
        FileObject dir = createFixture("sourcelvl");
        Project project = ProjectManager.getDefault().findProject(dir);
        assertNotNull(project);
        Lookup additional = BldLookupProviders.createBldProvider()
                .createAdditionalLookup(Lookups.singleton(project));
        SourceLevelQueryImplementation2 impl = additional.lookup(SourceLevelQueryImplementation2.class);
        assertNotNull(impl);

        FileObject src = findSource(dir);
        SourceLevelQueryImplementation2.Result result = impl.getSourceLevel(src);
        assertNotNull(result);
        SourceLevelQueryImplementation2.Result2 result2 = (SourceLevelQueryImplementation2.Result2) result;
        // the model is not enriched in the test, the release is not known yet
        assertNull(result2.getSourceLevel());
        assertSame(SourceLevelQuery.Profile.DEFAULT, result2.getProfile());
        // the same result instance is returned for the same file
        assertSame(result, impl.getSourceLevel(src));
    }

    private FileObject findSource(FileObject dir) {
        FileObject src = dir.getFileObject("src/main/java/toyapp/Main.java"); //NOI18N
        assertNotNull(src);
        return src;
    }

}
