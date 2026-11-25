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
package org.netbeans.modules.acp.ui.chat;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Font;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.List;
import java.util.function.Consumer;
import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.KeyStroke;
import javax.swing.ListCellRenderer;
import javax.swing.ListSelectionModel;
import javax.swing.UIManager;
import org.netbeans.modules.acp.api.AcpCommand;
import org.netbeans.modules.acp.ui.HtmlUtils;

/**
 * Lists agent commands in a scrolling popup of bounded height, so that an
 * agent offering many commands does not fill the screen. Each row shows the
 * command name and its description on one line, cut to fit; the full text
 * is in the row's tooltip.
 */
final class AcpCommandPopup {

    static final int MAX_VISIBLE_ROWS = 10;
    private static final int ROW_WIDTH = 420;
    private static final int TOOLTIP_WIDTH = 360;

    private final JPopupMenu popup = new JPopupMenu();
    private final JList<AcpCommand> list;
    private final Consumer<AcpCommand> onSelect;

    /**
     * @param commands the commands to list, in display order; not empty
     * @param onSelect called with the chosen command, after the popup closes
     */
    AcpCommandPopup(List<AcpCommand> commands, Consumer<AcpCommand> onSelect) {
        this.onSelect = onSelect;
        list = new JList<>(commands.toArray(AcpCommand[]::new));
        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        list.setCellRenderer(new CommandRenderer());
        list.setFixedCellWidth(ROW_WIDTH);
        list.setVisibleRowCount(Math.min(MAX_VISIBLE_ROWS, commands.size()));
        list.setSelectedIndex(0);
        list.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                int index = list.locationToIndex(e.getPoint());
                if (index >= 0 && list.getCellBounds(index, index).contains(e.getPoint())) {
                    list.setSelectedIndex(index);
                    selectCurrent();
                }
            }
        });
        list.getInputMap(JComponent.WHEN_FOCUSED)
                .put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "selectCommand");
        list.getActionMap().put("selectCommand", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                selectCurrent();
            }
        });
        JScrollPane scroll = new JScrollPane(list,
                JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED,
                JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        popup.add(scroll);
    }

    /**
     * Shows the popup without taking focus, so the user keeps typing in the
     * invoker; the invoker forwards navigation keys with {@link #moveSelection}
     * and {@link #selectCurrent}.
     */
    void showUnfocused(Component invoker, int x, int y) {
        popup.setFocusable(false);
        list.setFocusable(false);
        popup.show(invoker, x, y);
    }

    /** Shows the popup and focuses the list, for keyboard navigation in it. */
    void showFocused(Component invoker, int x, int y) {
        popup.show(invoker, x, y);
        list.requestFocusInWindow();
    }

    boolean isVisible() {
        return popup.isVisible();
    }

    void hide() {
        popup.setVisible(false);
    }

    /** Moves the selection by {@code delta} rows, stopping at either end. */
    void moveSelection(int delta) {
        int size = list.getModel().getSize();
        int index = Math.max(0, Math.min(size - 1, list.getSelectedIndex() + delta));
        list.setSelectedIndex(index);
        list.ensureIndexIsVisible(index);
    }

    void selectCurrent() {
        AcpCommand command = list.getSelectedValue();
        hide();
        if (command != null) {
            onSelect.accept(command);
        }
    }

    JList<AcpCommand> list() {
        return list;
    }

    /** Collapses a description to one line for display in a row. */
    static String oneLine(String description) {
        if (description == null) {
            return "";
        }
        return description.strip().replaceAll("\\s+", " ");
    }

    private static final class CommandRenderer extends JPanel
            implements ListCellRenderer<AcpCommand> {

        private final JLabel name = new JLabel();
        private final JLabel description = new JLabel();

        CommandRenderer() {
            super(new BorderLayout());
            setBorder(BorderFactory.createEmptyBorder(2, 6, 2, 6));
            // The agent names its commands.
            HtmlUtils.plain(name);
            HtmlUtils.plain(description);
            name.setFont(name.getFont().deriveFont(Font.BOLD));
            description.setFont(description.getFont().deriveFont(
                    description.getFont().getSize2D() - 1f));
            add(name, BorderLayout.NORTH);
            add(description, BorderLayout.SOUTH);
        }

        @Override
        public Component getListCellRendererComponent(JList<? extends AcpCommand> list,
                AcpCommand command, int index, boolean selected, boolean focused) {
            name.setText(command.name());
            String text = oneLine(command.description());
            // A blank line keeps every row the same height.
            description.setText(text.isEmpty() ? " " : text);
            Color foreground = selected ? list.getSelectionForeground() : list.getForeground();
            setBackground(selected ? list.getSelectionBackground() : list.getBackground());
            name.setForeground(foreground);
            description.setForeground(selected ? foreground : secondaryForeground());
            setToolTipText(text.isEmpty() ? null : "<html><b>"
                    + HtmlUtils.escapeHtml(command.name()) + "</b><div style='width:"
                    + TOOLTIP_WIDTH + "px'>"
                    + HtmlUtils.escapeHtml(command.description().strip()).replace("\n", "<br>")
                    + "</div></html>");
            return this;
        }

        private static Color secondaryForeground() {
            Color color = UIManager.getColor("Label.disabledForeground");
            return color != null ? color : Color.GRAY;
        }
    }
}
