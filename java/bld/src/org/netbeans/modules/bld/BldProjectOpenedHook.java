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

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.netbeans.api.java.classpath.ClassPath;
import org.netbeans.api.java.classpath.GlobalPathRegistry;
import org.netbeans.spi.java.classpath.ClassPathProvider;
import org.netbeans.spi.project.ui.ProjectOpenedHook;

/**
 * Registers the classpaths of an open bld project in the
 * {@link GlobalPathRegistry} and unregisters them again when the project is
 * closed (the freeform project pattern). The background indexer, Fast Open
 * and stack trace hyperlinking read the registry, not the
 * {@code Sources} service, so without this they would never see bld projects.
 * <ul>
 * <li>{@code SOURCE} — the build, main and test source roots</li>
 * <li>{@code COMPILE} — the project compile classpaths (main and test) plus
 * the bld tooling classpath of the build script, so that dependency classes
 * are indexed for go-to-class</li>
 * <li>{@code EXECUTE} — the project execute classpath</li>
 * </ul>
 * The registered classpaths are computed once, when the project is opened
 * (from the model as it is at that time); a project closed and reopened
 * picks up any changes. The exact same {@link ClassPath} instances are
 * unregistered on close, as the registry requires.
 *
 * @author mbien
 */
final class BldProjectOpenedHook extends ProjectOpenedHook {

    private static final Logger LOGGER = Logger.getLogger(BldProjectOpenedHook.class.getName());

    private final BldProject project;
    private final Map<String, List<ClassPath>> registered = new HashMap<>();

    BldProjectOpenedHook(BldProject project) {
        this.project = project;
    }

    @Override
    public void projectOpened() {
        BldModel model = project.getModel();
        ClassPathProvider provider = project.getLookup().lookup(ClassPathProvider.class);

        register(ClassPath.SOURCE, List.of(
                provider.findClassPath(model.srcBldJava(), ClassPath.SOURCE),
                provider.findClassPath(model.srcMainJava(), ClassPath.SOURCE),
                provider.findClassPath(model.srcTestJava(), ClassPath.SOURCE)
        ));
        register(ClassPath.COMPILE, List.of(
                provider.findClassPath(model.srcBldJava(), ClassPath.COMPILE),
                provider.findClassPath(model.srcMainJava(), ClassPath.COMPILE),
                provider.findClassPath(model.srcTestJava(), ClassPath.COMPILE)
        ));
        register(ClassPath.EXECUTE, List.of(
                provider.findClassPath(model.srcMainJava(), ClassPath.EXECUTE)
        ));
    }

    private void register(String type, List<ClassPath> classpaths) {
        List<ClassPath> interesting = new ArrayList<>();
        for (ClassPath cp : classpaths) {
            if (cp != null && !cp.entries().isEmpty() && !interesting.contains(cp)) {
                interesting.add(cp);
            }
        }
        if (interesting.isEmpty()) {
            return;
        }
        registered.put(type, List.copyOf(interesting));
        GlobalPathRegistry.getDefault().register(type, interesting.toArray(ClassPath[]::new));
    }

    @Override
    public void projectClosed() {
        Map<String, List<ClassPath>> toUnregister = new HashMap<>(registered);
        registered.clear();
        for (Map.Entry<String, List<ClassPath>> e : toUnregister.entrySet()) {
            try {
                GlobalPathRegistry.getDefault().unregister(e.getKey(), e.getValue().toArray(ClassPath[]::new));
            } catch (IllegalArgumentException ex) {
                LOGGER.log(Level.FINE, "Could not unregister bld " + e.getKey() + " classpaths", ex); //NOI18N
            }
        }
    }

}
