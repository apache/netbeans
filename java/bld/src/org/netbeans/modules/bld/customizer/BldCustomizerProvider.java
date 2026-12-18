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

package org.netbeans.modules.bld.customizer;

import java.awt.Dialog;
import java.awt.EventQueue;
import java.awt.event.ActionEvent;
import org.netbeans.api.project.Project;
import org.netbeans.api.project.ProjectUtils;
import org.netbeans.modules.bld.BldProject;
import org.netbeans.spi.project.ProjectServiceProvider;
import org.netbeans.spi.project.ui.CustomizerProvider;
import org.netbeans.spi.project.ui.support.ProjectCustomizer;
import org.openide.util.HelpCtx;
import org.openide.util.Lookup;
import org.openide.util.Mutex;
import org.openide.util.NbBundle.Messages;
import org.openide.util.lookup.Lookups;

/**
 * The project properties dialog of a bld project, composed from the
 * {@link ProjectCustomizer.CompositeCategoryProvider}s registered for the
 * bld project type (the "Java" category is contributed by the
 * {@code BldJavaPanel} of this module).
 *
 * @author mbien
 */
@ProjectServiceProvider(
        service = CustomizerProvider.class,
        projectType = BldProject.PROJECT_TYPE)
public class BldCustomizerProvider implements CustomizerProvider {

    private static final HelpCtx HELP_CTX = new HelpCtx("bld_settings"); //NOI18N

    private final Project project;

    public BldCustomizerProvider(Project project) {
        this.project = project;
    }

    @Messages({
        "# {0} - project display name",
        "TIT_Project_Properties=Project Properties - {0}"
    })
    @Override
    public void showCustomizer() {
        String displayName = ProjectUtils.getInformation(project).getDisplayName();
        Mutex.EVENT.readAccess(() -> {
            assert EventQueue.isDispatchThread();
            Lookup context = Lookups.singleton(project);
            Dialog dialog = ProjectCustomizer.createCustomizerDialog(
                    "Projects/" + BldProject.PROJECT_TYPE + "/Customizer", //NOI18N
                    context,
                    null,
                    (ActionEvent ae) -> {/*noop*/},
                    null,
                    HELP_CTX);
            dialog.setTitle(Bundle.TIT_Project_Properties(displayName));
            dialog.setModal(true);
            dialog.setVisible(true);
        });
    }

}
