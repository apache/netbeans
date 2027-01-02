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
package org.netbeans.modules.project.ui;

import java.util.ArrayDeque;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import org.netbeans.api.progress.ProgressHandle;
import org.netbeans.api.project.Project;
import org.netbeans.api.project.ProjectUtils;
import static org.netbeans.modules.project.ui.Bundle.OpenProjectList_deleted_project;
import static org.netbeans.modules.project.ui.Bundle.OpenProjectList_finding_subprojects;
import org.netbeans.spi.project.ProjectContainerProvider;
import org.netbeans.spi.project.SubprojectProvider;
import org.openide.awt.StatusDisplayer;
import org.openide.filesystems.FileUtil;

/**
 * Helper class to handle computation of subprojects for projects. Instantiate
 * once and then query via {@link #getSubprojects} as many times as necessary.
 * The computed results are cached.
 */
public final class SubprojectsResolver {
    private final Map<Project, Set<? extends Project>> subprojectsCache = new HashMap<>(); // #59098

    final Set<? extends Project> getSubprojects(Project p, ProgressHandle handle, boolean[] recurseOut) {
        boolean recurse = true;
        Set<? extends Project> subprojects = subprojectsCache.get(p);
        if (subprojects == null) {
            ProjectContainerProvider pcp = p.getLookup().lookup(ProjectContainerProvider.class);
            if (pcp != null) {
                if (handle != null) {
                    handle.progress(OpenProjectList_finding_subprojects(ProjectUtils.getInformation(p).getDisplayName()));
                }
                ProjectContainerProvider.Result res = pcp.getContainedProjects();
                subprojects = res.getProjects();
                if (res.isRecursive()) {
                    recurse = false;
                }
            } else {
                SubprojectProvider spp = p.getLookup().lookup(SubprojectProvider.class);
                if (spp != null) {
                    if (handle != null) {
                        handle.progress(OpenProjectList_finding_subprojects(ProjectUtils.getInformation(p).getDisplayName()));
                    }
                    subprojects = spp.getSubprojects();
                } else {
                    subprojects = Collections.emptySet();
                }
            }
            subprojectsCache.put(p, subprojects);
        }
        recurseOut[0] = recurse;
        return subprojects;
    }

    /** Processes given set of projects. When {@code includeSubprojects} is
     * {@code true}, then it computes also transitive closure of all projects.
     *
     * @param core the core set of projects to process
     * @param canceled either {@code null} or an instance of boolean holder to cancel
     *   the computation
     * @param includeSubprojects should subprojects be counted
     * @param handle {@code null} or handle to report progress to
     * @param maxWork maximum work to report - only needed when {@code handle} is specified
     * @param currentWork the current work in the {@code handle}
     * @return the projects to process
     */
    public final Set<Project> getSubprojectsClosure(
        Collection<Project> core,
        AtomicBoolean canceled,
        boolean includeSubprojects,
        ProgressHandle handle,
        double maxWork,
        double currentWork
    ) {
        Queue<Project> toHandle = new ArrayDeque<>(core);
        Set<Project> projectsToOpen = new LinkedHashSet<>();
        while (!toHandle.isEmpty()) {
            if (canceled != null && canceled.get()) {
                break;
            }

            Project p = toHandle.remove();
            assert p != null;
            if (!p.getProjectDirectory().isValid()) {
                StatusDisplayer.getDefault().setStatusText(OpenProjectList_deleted_project(FileUtil.getFileDisplayName(p.getProjectDirectory())));
                continue;
            }
            boolean[] recurse = new boolean[1];
            Set<? extends Project> subprojects = includeSubprojects ?
                    getSubprojects(p, handle, recurse)
                    :
                    Collections.<Project>emptySet();
            projectsToOpen.add(p);

            for (Project sub : subprojects) {
                assert sub != null;
                if (sub != null && /** #224592 we need to test for null sub as some subprojectProvider implementations could be faulty and return null and with final releases assert won't fire */
                        !projectsToOpen.contains(sub) && !toHandle.contains(sub)) {
                    if (recurse[0]) {
                        toHandle.add(sub);
                    } else {
                        projectsToOpen.add(sub);
                    }
                }
            }

            double workPerOneProject = (maxWork - currentWork) / (toHandle.size() + 1);
            int lastState = (int) currentWork;

            currentWork += workPerOneProject;

            if (handle != null && lastState < (int) currentWork) {
                handle.progress((int) currentWork);
            }
        }
        return projectsToOpen;
    }
}
