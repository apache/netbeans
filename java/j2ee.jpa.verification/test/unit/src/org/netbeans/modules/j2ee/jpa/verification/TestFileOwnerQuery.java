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
package org.netbeans.modules.j2ee.jpa.verification;

import org.netbeans.api.java.classpath.ClassPath;
import org.netbeans.api.project.Project;
import org.netbeans.spi.project.FileOwnerQueryImplementation;
import org.openide.filesystems.FileObject;
import org.openide.util.Lookup;
import org.openide.util.lookup.ServiceProvider;

/**
 * Makes every test source root a (minimal) project, JPA hints need an owner project.
 */
@ServiceProvider(service = FileOwnerQueryImplementation.class, position = 10)
public class TestFileOwnerQuery implements FileOwnerQueryImplementation {

    @Override
    public Project getOwner(java.net.URI file) {
        return null;
    }

    @Override
    public Project getOwner(FileObject file) {
        ClassPath source = ClassPath.getClassPath(file, ClassPath.SOURCE);
        FileObject root = source != null ? source.findOwnerRoot(file) : null;
        return root != null ? new TestProject(root) : null;
    }

    private static final class TestProject implements Project {

        private final FileObject dir;

        TestProject(FileObject dir) {
            this.dir = dir;
        }

        @Override
        public FileObject getProjectDirectory() {
            return dir;
        }

        @Override
        public Lookup getLookup() {
            return Lookup.EMPTY;
        }

        @Override
        public boolean equals(Object obj) {
            return obj instanceof TestProject && ((TestProject) obj).dir.equals(dir);
        }

        @Override
        public int hashCode() {
            return dir.hashCode();
        }
    }
}
