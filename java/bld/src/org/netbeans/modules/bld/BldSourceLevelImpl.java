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

import java.beans.PropertyChangeListener;
import java.util.Map;
import java.util.Objects;
import java.util.WeakHashMap;
import javax.swing.event.ChangeListener;
import org.netbeans.api.java.queries.SourceLevelQuery;
import org.netbeans.spi.java.queries.SourceLevelQueryImplementation2;
import org.openide.filesystems.FileObject;
import org.openide.util.ChangeSupport;
import org.openide.util.WeakListeners;

/**
 * The source level of a bld project: the {@code javaRelease} set in the bld
 * build class, read (asynchronously) from the bld MCP server. Contributed to
 * the project's lookup by {@link BldLookupProviders}; the
 * {@code org.netbeans.modules.java.project} module's query implementation
 * delegates to it (it looks up the implementation in the owning project).
 *
 * @author mbien
 */
final class BldSourceLevelImpl implements SourceLevelQueryImplementation2 {

    private final BldProject project;
    private final Map<FileObject, Result2> cache = new WeakHashMap<>();

    BldSourceLevelImpl(BldProject project) {
        this.project = project;
    }

    @Override
    public Result getSourceLevel(FileObject javaFile) {
        synchronized (cache) {
            return cache.computeIfAbsent(javaFile, k -> new ResultImpl());
        }
    }

    private final class ResultImpl implements Result2 {

        private final ChangeSupport cs = new ChangeSupport(this);
        private final PropertyChangeListener pcl = WeakListeners.propertyChange((e) -> {
            if (BldProject.PROP_JAVA_RELEASE.equals(e.getPropertyName())) {
                cachedLevel = null;
                cs.fireChange();
            }
        }, project);
        private String cachedLevel = null;

        ResultImpl() {
            project.addPropertyChangeListener(pcl);
        }

        @Override
        public String getSourceLevel() {
            if (cachedLevel == null) {
                Integer release = project.javaRelease();
                cachedLevel = Objects.toString(release, null);
            }
            return cachedLevel;
        }

        @Override
        public SourceLevelQuery.Profile getProfile() {
            return SourceLevelQuery.Profile.DEFAULT;
        }

        @Override
        public void addChangeListener(ChangeListener listener) {
            cs.addChangeListener(listener);
        }

        @Override
        public void removeChangeListener(ChangeListener listener) {
            cs.removeChangeListener(listener);
        }

    }

}
