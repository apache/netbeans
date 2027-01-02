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

package org.netbeans.modules.bld.ui;

import java.awt.event.ActionEvent;
import java.beans.PropertyChangeEvent;
import java.beans.PropertyChangeListener;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import javax.swing.GroupLayout;
import javax.swing.GroupLayout.Alignment;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.LayoutStyle;
import javax.swing.SwingUtilities;
import javax.swing.border.EmptyBorder;
import org.netbeans.api.java.platform.JavaPlatform;
import org.netbeans.api.java.platform.JavaPlatformManager;
import org.netbeans.api.java.platform.PlatformsCustomizer;
import org.netbeans.modules.bld.BldProject;
import org.netbeans.modules.bld.BldProjectSettings;
import org.netbeans.spi.project.ui.support.ProjectCustomizer;
import org.openide.util.Lookup;
import org.openide.util.NbBundle.Messages;
import org.openide.util.WeakListeners;

/**
 * The "Java" category of the bld project properties: a single picker for the
 * JDK the project is built and run with, and a read-only display of the Java
 * release (compile target) taken from the bld build class. The release cannot
 * be changed here: it is a value in the build class, edited by hand (bld has
 * no separate configuration file). The release is read from the model the
 * project loads asynchronously from the bld MCP server, so the label shows
 * an ellipsis until the model is loaded and updates if the value changes
 * later.
 * <p>
 * The category is contributed to the project properties dialog of the bld
 * project type by {@link #javaPanelProvider()}; the selectable runtimes are
 * the IDE's installed Java platforms, the default entry is the default
 * platform (the JDK the IDE runs on). The platforms are ordered with the
 * default platform first, then newest JDK version first (the display name
 * as tie-breaker), like the other project types.
 *
 * @author mbien
 */
final class BldJavaPanel extends JPanel implements PropertyChangeListener {

    @ProjectCustomizer.CompositeCategoryProvider.Registration(
            projectType = BldProject.PROJECT_TYPE,
            category = "java",
            categoryLabel = "#category.Java",
            position = 100)
    public static ProjectCustomizer.CompositeCategoryProvider javaPanelProvider() {
        return new ProjectCustomizer.CompositeCategoryProvider() {
            @Override
            public ProjectCustomizer.Category createCategory(Lookup context) {
                return null;
            }

            @Override
            public JComponent createComponent(ProjectCustomizer.Category category, Lookup context) {
                BldProject project = context.lookup(BldProject.class);
                if (project == null) {
                    return null;
                }
                JavaPlatformManager manager = JavaPlatformManager.getDefault();
                BldJavaPanel panel = new BldJavaPanel(
                        List.of(manager.getInstalledPlatforms()),
                        manager.getDefaultPlatform(),
                        project);
                panel.setPlatformId(BldProjectSettings.getPlatformId(project));
                category.setStoreListener((ActionEvent e) -> BldProjectSettings.setPlatformId(project, panel.getPlatformId()));
                return panel;
            }
        };
    }

    private final BldProject project;
    private final String defaultId;
    private final JComboBox<Entry> cbRuntime;
    private final JButton btManage;
    private final JLabel lblReleaseValue;

    @Messages({
        "LBL_Runtime=Java runtime:",
        "LBL_Release=Java release:",
        "LBL_Manage=Manage\u2026",
        "TT_Runtime=The JDK the project is built and run with",
        "TT_Release=The compile target from the bld build class. To change it, edit javaRelease in the build class."
    })
    @SuppressWarnings("OverridableMethodCallInConstructor")
    BldJavaPanel(List<JavaPlatform> platforms, JavaPlatform defaultPlatform, BldProject project) {
        this.project = project;
        this.defaultId = BldProjectSettings.platformId(defaultPlatform);
        cbRuntime = new JComboBox<>();
        cbRuntime.setToolTipText(Bundle.TT_Runtime());
        btManage = new JButton(Bundle.LBL_Manage());
        btManage.addActionListener(e -> PlatformsCustomizer.showCustomizer(null));
        lblReleaseValue = new JLabel(releaseText());
        lblReleaseValue.setToolTipText(Bundle.TT_Release());
        // the release comes from the asynchronously loaded model, keep the
        // label in sync (the listener detaches when this panel is GC'd)
        project.addPropertyChangeListener(WeakListeners.propertyChange(this, project));
        populate(platforms);
        buildLayout();
    }

    /**
     * The text of the release label: the release if known, an ellipsis
     * while the model is still loading, a dash if the build class does not
     * set one.
     */
    private String releaseText() {
        Integer release = project.javaRelease();
        if (release != null) {
            return Integer.toString(release);
        }
        return project.modelLoaded() ? "-" : "\u2026"; //NOI18N
    }

    @Override
    public void propertyChange(PropertyChangeEvent evt) {
        if (!BldProject.PROP_JAVA_RELEASE.equals(evt.getPropertyName())
                && !BldProject.PROP_MODEL.equals(evt.getPropertyName())) {
            return;
        }
        Runnable update = () -> lblReleaseValue.setText(releaseText());
        if (SwingUtilities.isEventDispatchThread()) {
            update.run();
        } else {
            SwingUtilities.invokeLater(update);
        }
    }

    /**
     * Selects the platform with the given ID, falling back to the first
     * entry (or the default platform) if the ID is unknown.
     *
     * @param id the platform ID, or {@code null} to select the default
     */
    void setPlatformId(String id) {
        Entry selected = null;
        for (int i = 0; i < cbRuntime.getModel().getSize(); i++) {
            Entry entry = cbRuntime.getModel().getElementAt(i);
            if (id == null ? Objects.equals(entry.id, defaultId) : entry.id.equals(id)) {
                selected = entry;
                break;
            }
        }
        cbRuntime.setSelectedItem(selected != null
                ? selected
                : cbRuntime.getModel().getElementAt(0));
    }

    /**
     * The ID of the currently selected platform.
     *
     * @return the platform ID, never null (the default if nothing is
     * selected)
     */
    String getPlatformId() {
        Entry entry = (Entry) cbRuntime.getSelectedItem();
        return entry != null ? entry.id : defaultId;
    }

    /**
     * Orders the platforms for the selection combo: the default platform
     * first (like the other project types), then newest JDK version first,
     * the display name as tie-breaker.
     *
     * @param platforms the platforms to order
     * @param defaultId the ID of the default platform
     * @return the platforms in combo order
     */
    static List<JavaPlatform> orderedPlatforms(List<JavaPlatform> platforms, String defaultId) {
        List<JavaPlatform> ordered = new ArrayList<>(platforms);
        ordered.sort(Comparator
                .comparing((JavaPlatform p) -> Objects.equals(BldProjectSettings.platformId(p), defaultId) ? 0 : 1)
                .thenComparing(p -> p.getSpecification().getJdkVersion(), Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(JavaPlatform::getDisplayName));
        return ordered;
    }

    private void populate(List<JavaPlatform> platforms) {
        for (JavaPlatform platform : orderedPlatforms(platforms, defaultId)) {
            String id = BldProjectSettings.platformId(platform);
            if (id != null) {
                cbRuntime.addItem(new Entry(id, platform.getDisplayName()));
            }
        }
    }

    private void buildLayout() {
        setBorder(new EmptyBorder(12, 12, 12, 12));
        JLabel lblRuntime = new JLabel(Bundle.LBL_Runtime());
        JLabel lblRelease = new JLabel(Bundle.LBL_Release());
        int labelWidth = Math.max(lblRuntime.getPreferredSize().width, lblRelease.getPreferredSize().width);
        GroupLayout layout = new GroupLayout(this);
        setLayout(layout);
        layout.setHorizontalGroup(layout.createSequentialGroup()
                .addGroup(layout.createParallelGroup(Alignment.LEADING)
                        .addComponent(lblRuntime, labelWidth, labelWidth, labelWidth)
                        .addComponent(lblRelease, labelWidth, labelWidth, labelWidth))
                .addGap(8, 8, 8)
                .addGroup(layout.createParallelGroup(Alignment.LEADING)
                        .addGroup(layout.createSequentialGroup()
                                .addComponent(cbRuntime, 260, 260, Short.MAX_VALUE)
                                .addPreferredGap(LayoutStyle.ComponentPlacement.RELATED)
                                .addComponent(btManage))
                        .addComponent(lblReleaseValue))
                .addGap(0, 0, Short.MAX_VALUE));
        layout.setVerticalGroup(layout.createSequentialGroup()
                .addGroup(layout.createParallelGroup(Alignment.BASELINE)
                        .addComponent(lblRuntime)
                        .addComponent(cbRuntime)
                        .addComponent(btManage))
                .addPreferredGap(LayoutStyle.ComponentPlacement.UNRELATED)
                .addGroup(layout.createParallelGroup(Alignment.BASELINE)
                        .addComponent(lblRelease)
                        .addComponent(lblReleaseValue))
                .addGap(0, 0, Short.MAX_VALUE));
        layout.setAutoCreateGaps(false);
        layout.setAutoCreateContainerGaps(true);
    }

    /** A platform entry in the selection combo. */
    private record Entry(String id, String name) {

        @Override
        public String toString() {
            return name;
        }

    }

}
