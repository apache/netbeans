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
package org.netbeans.modules.docker.ui.run;

import java.awt.Component;
import java.util.ArrayList;
import java.util.List;
import javax.swing.event.ChangeListener;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.AbstractTableModel;
import org.netbeans.modules.docker.ui.UiUtils;
import org.openide.util.ChangeSupport;
import org.openide.util.NbBundle;

/**
 *
 * @author Petr Hejl
 */
public class RunContainerPropertiesVisual extends javax.swing.JPanel {

    private final ChangeSupport changeSupport = new ChangeSupport(this);

    private final VolumesModel volumesModel = new VolumesModel();

    /**
     * Creates new form ContainerImagePanel
     */
    public RunContainerPropertiesVisual() {
        initComponents();
        volumesTable.setModel(volumesModel);
        volumesTable.putClientProperty("terminateEditOnFocusLost", Boolean.TRUE); // NOI18N
        volumesModel.addRow(new VolumeMapping("", ""));
        volumesModel.addTableModelListener(e -> changeSupport.fireChange());
        volumesTable.getSelectionModel().addListSelectionListener(e -> updateDeleteButton());
        volumesTable.setVisible(mountVolumesCheckBox.isSelected());
        nameTextField.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                changeSupport.fireChange();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                changeSupport.fireChange();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                changeSupport.fireChange();
            }
        });
    }

    public void addChangeListener(ChangeListener l) {
        changeSupport.addChangeListener(l);
    }

    public void removeChangeListener(ChangeListener l) {
        changeSupport.removeChangeListener(l);
    }

    @NbBundle.Messages("LBL_RunContainerProperties=Container Properties")
    @Override
    public String getName() {
        return Bundle.LBL_RunContainerProperties();
    }

    public String getContainerName() {
        return UiUtils.getValue(nameTextField);
    }

    public void setContainerName(String name) {
        nameTextField.setText(name);
    }

    public String getCommand() {
        return UiUtils.getValue(commandTextField);
    }

    public void setCommand(String command) {
        commandTextField.setText(command);
    }

    public String getUser() {
        return UiUtils.getValue(userTextField);
    }

    public void setUser(String user) {
        userTextField.setText(user);
    }

    public boolean isInteractive() {
        return interactiveCheckBox.isSelected();
    }

    public void setInteractive(boolean interactive) {
        interactiveCheckBox.setSelected(interactive);
    }

    public boolean hasTty() {
        return ttyCheckBox.isSelected();
    }

    public void setTty(boolean tty) {
        ttyCheckBox.setSelected(tty);
    }
    
    public boolean isPrivileged() {
        return privilegedCheckBox.isSelected();
    }
    
    public void setPrivileged(boolean privileged) {
        privilegedCheckBox.setSelected(privileged);
    }
    
    public boolean areMountVolumesSelected() {
        return mountVolumesCheckBox.isSelected();
    }
    
    public void setMountVolumesSelected(boolean selected) {
        mountVolumesCheckBox.setSelected(selected);
    }

    /**
     * Returns the trimmed volume mappings, skipping rows left entirely
     * empty. Partially filled rows are returned so that they can be
     * reported by validation.
     */
    public List<VolumeMapping> getVolumes() {
        List<VolumeMapping> result = new ArrayList<>();
        for (VolumeMapping mapping : volumesModel.getMappings()) {
            if (!mapping.isBlank()) {
                result.add(mapping.trimmed());
            }
        }
        return result;
    }

    public void setVolumes(List<VolumeMapping> volumes) {
        if (volumesTable.isEditing()) {
            volumesTable.getCellEditor().cancelCellEditing();
        }
        volumesModel.setMappings(volumes);
        if (volumesModel.getRowCount() == 0) {
            volumesModel.addRow(new VolumeMapping("", ""));
        }
    }

    /**
     * Commits a cell edit in progress, so that {@link #getVolumes()} sees it.
     * Not done by {@code getVolumes()} itself: the resulting model change
     * triggers validation, which reads the volumes again.
     */
    public void stopVolumesEditing() {
        if (volumesTable.isEditing()) {
            volumesTable.getCellEditor().stopCellEditing();
        }
    }

    private void updateDeleteButton() {
        deleteButton.setEnabled(mountVolumesCheckBox.isSelected() && volumesTable.getSelectedRowCount() > 0);
    }

    private static final class VolumesModel extends AbstractTableModel {

        private static final int HOST_PATH_COLUMN = 0;

        private static final int CONTAINER_PATH_COLUMN = 1;

        private final List<VolumeMapping> mappings = new ArrayList<>();

        @Override
        public int getRowCount() {
            return mappings.size();
        }

        @Override
        public int getColumnCount() {
            return 2;
        }

        @Override
        public Object getValueAt(int rowIndex, int columnIndex) {
            VolumeMapping mapping = mappings.get(rowIndex);
            switch (columnIndex) {
                case HOST_PATH_COLUMN -> { return mapping.hostPath(); }
                case CONTAINER_PATH_COLUMN -> { return mapping.containerPath(); }
                default -> throw new IllegalStateException("Unknown column index: " + columnIndex);
            }
        }

        @Override
        public void setValueAt(Object aValue, int rowIndex, int columnIndex) {
            if (rowIndex < 0 || rowIndex >= mappings.size()) {
                return;
            }
            VolumeMapping mapping = mappings.get(rowIndex);
            switch (columnIndex) {
                case HOST_PATH_COLUMN -> mappings.set(rowIndex, new VolumeMapping((String) aValue, mapping.containerPath()));
                case CONTAINER_PATH_COLUMN -> mappings.set(rowIndex, new VolumeMapping(mapping.hostPath(), (String) aValue));
                default -> throw new IllegalStateException("Unknown column index: " + columnIndex);
            }
            fireTableCellUpdated(rowIndex, columnIndex);
        }

        @NbBundle.Messages({
            "LBL_VolumeHostPath=Host path",
            "LBL_VolumeContainerPath=Container path"
        })
        @Override
        public String getColumnName(int columnIndex) {
            switch (columnIndex) {
                case HOST_PATH_COLUMN -> { return Bundle.LBL_VolumeHostPath(); }
                case CONTAINER_PATH_COLUMN -> { return Bundle.LBL_VolumeContainerPath(); }
                default -> throw new IllegalStateException("Unknown column index: " + columnIndex);
            }
        }

        @Override
        public Class<?> getColumnClass(int columnIndex) {
            return String.class;
        }

        @Override
        public boolean isCellEditable(int rowIndex, int columnIndex) {
            return true;
        }

        public void addRow(VolumeMapping mapping) {
            mappings.add(mapping);
            fireTableRowsInserted(mappings.size() - 1, mappings.size() - 1);
        }

        public void removeRow(int row) {
            mappings.remove(row);
            fireTableRowsDeleted(row, row);
        }

        public List<VolumeMapping> getMappings() {
            return new ArrayList<>(mappings);
        }

        public void setMappings(List<VolumeMapping> mappings) {
            this.mappings.clear();
            this.mappings.addAll(mappings);
            fireTableDataChanged();
        }
    }


    /**
     * This method is called from within the constructor to initialize the form.
     * WARNING: Do NOT modify this code. The content of this method is always
     * regenerated by the Form Editor.
     */
    @SuppressWarnings("unchecked")
    // <editor-fold defaultstate="collapsed" desc="Generated Code">//GEN-BEGIN:initComponents
    private void initComponents() {

        commandLabel = new javax.swing.JLabel();
        commandTextField = new javax.swing.JTextField();
        interactiveCheckBox = new javax.swing.JCheckBox();
        ttyCheckBox = new javax.swing.JCheckBox();
        nameLabel = new javax.swing.JLabel();
        nameTextField = new javax.swing.JTextField();
        userLabel = new javax.swing.JLabel();
        userTextField = new javax.swing.JTextField();
        privilegedCheckBox = new javax.swing.JCheckBox();
        mountVolumesCheckBox = new javax.swing.JCheckBox();
        addButton = new javax.swing.JButton();
        deleteButton = new javax.swing.JButton();
        jScrollPane2 = new javax.swing.JScrollPane();
        volumesTable = new javax.swing.JTable();

        commandLabel.setLabelFor(commandTextField);
        org.openide.awt.Mnemonics.setLocalizedText(commandLabel, org.openide.util.NbBundle.getMessage(RunContainerPropertiesVisual.class, "RunContainerPropertiesVisual.commandLabel.text")); // NOI18N

        org.openide.awt.Mnemonics.setLocalizedText(interactiveCheckBox, org.openide.util.NbBundle.getMessage(RunContainerPropertiesVisual.class, "RunContainerPropertiesVisual.interactiveCheckBox.text")); // NOI18N

        org.openide.awt.Mnemonics.setLocalizedText(ttyCheckBox, org.openide.util.NbBundle.getMessage(RunContainerPropertiesVisual.class, "RunContainerPropertiesVisual.ttyCheckBox.text")); // NOI18N

        nameLabel.setLabelFor(nameTextField);
        org.openide.awt.Mnemonics.setLocalizedText(nameLabel, org.openide.util.NbBundle.getMessage(RunContainerPropertiesVisual.class, "RunContainerPropertiesVisual.nameLabel.text")); // NOI18N

        nameTextField.setColumns(15);

        org.openide.awt.Mnemonics.setLocalizedText(userLabel, org.openide.util.NbBundle.getMessage(RunContainerPropertiesVisual.class, "RunContainerPropertiesVisual.userLabel.text")); // NOI18N

        org.openide.awt.Mnemonics.setLocalizedText(privilegedCheckBox, org.openide.util.NbBundle.getMessage(RunContainerPropertiesVisual.class, "RunContainerPropertiesVisual.privilegedCheckBox.text")); // NOI18N

        org.openide.awt.Mnemonics.setLocalizedText(mountVolumesCheckBox, org.openide.util.NbBundle.getMessage(RunContainerPropertiesVisual.class, "RunContainerPropertiesVisual.mountVolumesCheckBox.text")); // NOI18N
        mountVolumesCheckBox.addChangeListener(new javax.swing.event.ChangeListener() {
            public void stateChanged(javax.swing.event.ChangeEvent evt) {
                mountVolumesCheckBoxStateChanged(evt);
            }
        });

        org.openide.awt.Mnemonics.setLocalizedText(addButton, org.openide.util.NbBundle.getMessage(RunContainerPropertiesVisual.class, "RunContainerPropertiesVisual.addButton.text")); // NOI18N
        addButton.setEnabled(false);
        addButton.addActionListener(new java.awt.event.ActionListener() {
            public void actionPerformed(java.awt.event.ActionEvent evt) {
                addButtonActionPerformed(evt);
            }
        });

        org.openide.awt.Mnemonics.setLocalizedText(deleteButton, org.openide.util.NbBundle.getMessage(RunContainerPropertiesVisual.class, "RunContainerPropertiesVisual.deleteButton.text")); // NOI18N
        deleteButton.setEnabled(false);
        deleteButton.addActionListener(new java.awt.event.ActionListener() {
            public void actionPerformed(java.awt.event.ActionEvent evt) {
                deleteButtonActionPerformed(evt);
            }
        });

        volumesTable.setEnabled(false);
        volumesTable.setSelectionMode(javax.swing.ListSelectionModel.SINGLE_SELECTION);
        jScrollPane2.setViewportView(volumesTable);

        javax.swing.GroupLayout layout = new javax.swing.GroupLayout(this);
        this.setLayout(layout);
        layout.setHorizontalGroup(
            layout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
            .addComponent(interactiveCheckBox, javax.swing.GroupLayout.DEFAULT_SIZE, javax.swing.GroupLayout.DEFAULT_SIZE, Short.MAX_VALUE)
            .addComponent(ttyCheckBox, javax.swing.GroupLayout.DEFAULT_SIZE, javax.swing.GroupLayout.DEFAULT_SIZE, Short.MAX_VALUE)
            .addGroup(layout.createSequentialGroup()
                .addGroup(layout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
                    .addComponent(nameLabel)
                    .addComponent(commandLabel)
                    .addComponent(userLabel))
                .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                .addGroup(layout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
                    .addComponent(nameTextField)
                    .addComponent(commandTextField)
                    .addComponent(userTextField)))
            .addComponent(privilegedCheckBox, javax.swing.GroupLayout.DEFAULT_SIZE, javax.swing.GroupLayout.DEFAULT_SIZE, Short.MAX_VALUE)
            .addComponent(mountVolumesCheckBox, javax.swing.GroupLayout.DEFAULT_SIZE, javax.swing.GroupLayout.DEFAULT_SIZE, Short.MAX_VALUE)
            .addGroup(layout.createSequentialGroup()
                .addComponent(jScrollPane2, javax.swing.GroupLayout.DEFAULT_SIZE, 447, Short.MAX_VALUE)
                .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                .addGroup(layout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
                    .addComponent(addButton, javax.swing.GroupLayout.PREFERRED_SIZE, 88, javax.swing.GroupLayout.PREFERRED_SIZE)
                    .addComponent(deleteButton, javax.swing.GroupLayout.PREFERRED_SIZE, 88, javax.swing.GroupLayout.PREFERRED_SIZE)))
        );
        layout.setVerticalGroup(
            layout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
            .addGroup(layout.createSequentialGroup()
                .addGroup(layout.createParallelGroup(javax.swing.GroupLayout.Alignment.BASELINE)
                    .addComponent(nameLabel)
                    .addComponent(nameTextField, javax.swing.GroupLayout.PREFERRED_SIZE, javax.swing.GroupLayout.DEFAULT_SIZE, javax.swing.GroupLayout.PREFERRED_SIZE))
                .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                .addGroup(layout.createParallelGroup(javax.swing.GroupLayout.Alignment.BASELINE)
                    .addComponent(commandLabel)
                    .addComponent(commandTextField, javax.swing.GroupLayout.PREFERRED_SIZE, javax.swing.GroupLayout.DEFAULT_SIZE, javax.swing.GroupLayout.PREFERRED_SIZE))
                .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                .addGroup(layout.createParallelGroup(javax.swing.GroupLayout.Alignment.BASELINE)
                    .addComponent(userLabel)
                    .addComponent(userTextField, javax.swing.GroupLayout.PREFERRED_SIZE, javax.swing.GroupLayout.DEFAULT_SIZE, javax.swing.GroupLayout.PREFERRED_SIZE))
                .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.UNRELATED)
                .addComponent(interactiveCheckBox)
                .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.UNRELATED)
                .addComponent(ttyCheckBox)
                .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.UNRELATED)
                .addComponent(privilegedCheckBox)
                .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.UNRELATED)
                .addComponent(mountVolumesCheckBox)
                .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.UNRELATED)
                .addGroup(layout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
                    .addGroup(layout.createSequentialGroup()
                        .addComponent(addButton)
                        .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                        .addComponent(deleteButton)
                        .addContainerGap(75, Short.MAX_VALUE))
                    .addComponent(jScrollPane2, javax.swing.GroupLayout.PREFERRED_SIZE, 0, Short.MAX_VALUE)))
        );
    }// </editor-fold>//GEN-END:initComponents

    private void mountVolumesCheckBoxStateChanged(javax.swing.event.ChangeEvent evt) {//GEN-FIRST:event_mountVolumesCheckBoxStateChanged
        boolean selected = mountVolumesCheckBox.isSelected();
        volumesTable.setVisible(selected);
        volumesTable.setEnabled(selected);
        addButton.setEnabled(selected);
        updateDeleteButton();
        changeSupport.fireChange();
    }//GEN-LAST:event_mountVolumesCheckBoxStateChanged

    private void addButtonActionPerformed(java.awt.event.ActionEvent evt) {//GEN-FIRST:event_addButtonActionPerformed
        if (volumesTable.isEditing()) {
            volumesTable.getCellEditor().stopCellEditing();
        }
        volumesModel.addRow(new VolumeMapping("", ""));
        int row = volumesModel.getRowCount() - 1;
        volumesTable.setRowSelectionInterval(row, row);
        volumesTable.scrollRectToVisible(volumesTable.getCellRect(row, 0, true));
        if (volumesTable.editCellAt(row, 0)) {
            Component editor = volumesTable.getEditorComponent();
            if (editor != null) {
                editor.requestFocusInWindow();
            }
        }
    }//GEN-LAST:event_addButtonActionPerformed

    private void deleteButtonActionPerformed(java.awt.event.ActionEvent evt) {//GEN-FIRST:event_deleteButtonActionPerformed
        if (volumesTable.isEditing()) {
            volumesTable.getCellEditor().cancelCellEditing();
        }
        int selectedRow = volumesTable.getSelectedRow();
        if (selectedRow < 0) {
            return;
        }
        volumesModel.removeRow(selectedRow);
        int rowCount = volumesModel.getRowCount();
        if (rowCount > 0) {
            int newSelectedRow = Math.min(selectedRow, rowCount - 1);
            volumesTable.setRowSelectionInterval(newSelectedRow, newSelectedRow);
        }
    }//GEN-LAST:event_deleteButtonActionPerformed


    // Variables declaration - do not modify//GEN-BEGIN:variables
    private javax.swing.JButton addButton;
    private javax.swing.JLabel commandLabel;
    private javax.swing.JTextField commandTextField;
    private javax.swing.JButton deleteButton;
    private javax.swing.JCheckBox interactiveCheckBox;
    private javax.swing.JScrollPane jScrollPane2;
    private javax.swing.JCheckBox mountVolumesCheckBox;
    private javax.swing.JLabel nameLabel;
    private javax.swing.JTextField nameTextField;
    private javax.swing.JCheckBox privilegedCheckBox;
    private javax.swing.JCheckBox ttyCheckBox;
    private javax.swing.JLabel userLabel;
    private javax.swing.JTextField userTextField;
    private javax.swing.JTable volumesTable;
    // End of variables declaration//GEN-END:variables
}
