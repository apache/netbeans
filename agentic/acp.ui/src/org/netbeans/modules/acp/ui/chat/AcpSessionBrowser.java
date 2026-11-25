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
import java.awt.Component;
import java.awt.Dialog;
import java.awt.Dimension;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.FormatStyle;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.DefaultListCellRenderer;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.ListSelectionModel;
import org.netbeans.modules.acp.api.AcpConnection;
import org.netbeans.modules.acp.api.AcpSessionInfo;
import org.netbeans.modules.acp.ui.HtmlUtils;
import org.openide.DialogDescriptor;
import org.openide.DialogDisplayer;
import org.openide.NotifyDescriptor;
import org.openide.util.NbBundle;

@NbBundle.Messages({
    "TTL_SessionBrowser=Past Sessions",
    "# {0} - date and time of the last use", "# {1} - session title",
    "LBL_SessionEntry={0}  \u2014  {1}",
    "LBL_SessionNeverUsed=(no date)",
    "BTN_ResumeSession=Resume",
    "BTN_DeleteSession=Delete"
})
final class AcpSessionBrowser {

    private static final int SESSION_BROWSER_WIDTH = 600;
    private static final int MAX_TITLE_CHARS = 120;
    private static final int SESSION_BROWSER_HEIGHT = 250;

    private AcpSessionBrowser() {
    }

    static void show(List<AcpSessionInfo> sessions, AcpConnection connection,
            Consumer<AcpSessionInfo> resume, BiConsumer<AcpSessionInfo, Runnable> delete) {
        DefaultListModel<AcpSessionInfo> listModel = new DefaultListModel<>();
        JList<AcpSessionInfo> sessionList = buildSessionList(sessions, listModel,
                connection.getDescriptor().getName());

        JPanel browserPanel = new JPanel(new BorderLayout(4, 4));
        browserPanel.setPreferredSize(new Dimension(SESSION_BROWSER_WIDTH, SESSION_BROWSER_HEIGHT));
        browserPanel.add(new JScrollPane(sessionList), BorderLayout.CENTER);

        JButton resumeBtn = new JButton(Bundle.BTN_ResumeSession());
        resumeBtn.setEnabled(connection.supportsResumeSession());
        JButton deleteBtn = new JButton(Bundle.BTN_DeleteSession());
        deleteBtn.setEnabled(connection.supportsDeleteSession());
        JPanel buttonRow = new JPanel();
        buttonRow.setLayout(new BoxLayout(buttonRow, BoxLayout.X_AXIS));
        buttonRow.add(resumeBtn);
        buttonRow.add(Box.createHorizontalStrut(8));
        buttonRow.add(deleteBtn);
        browserPanel.add(buttonRow, BorderLayout.SOUTH);

        DialogDescriptor dd = new DialogDescriptor(browserPanel, Bundle.TTL_SessionBrowser(),
                true, new Object[]{NotifyDescriptor.CANCEL_OPTION}, NotifyDescriptor.CANCEL_OPTION,
                DialogDescriptor.DEFAULT_ALIGN, null, null);
        Dialog dialog = DialogDisplayer.getDefault().createDialog(dd);

        resumeBtn.addActionListener(ev -> {
            AcpSessionInfo selected = sessionList.getSelectedValue();
            if (selected != null) {
                dialog.dispose();
                resume.accept(selected);
            }
        });

        deleteBtn.addActionListener(ev -> {
            AcpSessionInfo selected = sessionList.getSelectedValue();
            if (selected != null) {
                delete.accept(selected, () -> {
                    listModel.removeElement(selected);
                    if (listModel.isEmpty()) {
                        dialog.dispose();
                    }
                });
            }
        });

        dialog.setVisible(true);
    }

    private static JList<AcpSessionInfo> buildSessionList(List<AcpSessionInfo> sessions,
            DefaultListModel<AcpSessionInfo> listModel, String agentName) {
        AcpSessionUsage usage = AcpSessionUsage.getDefault();
        Map<AcpSessionInfo, Instant> lastUse = new HashMap<>();
        for (AcpSessionInfo si : sessions) {
            lastUse.put(si, lastUse(si, usage.lastUse(agentName, si.sessionId())));
        }
        for (AcpSessionInfo si : sortByLastUse(sessions, lastUse)) {
            listModel.addElement(si);
        }
        JList<AcpSessionInfo> sessionList = new JList<>(listModel);
        sessionList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        sessionList.setCellRenderer(new SessionListCellRenderer(lastUse));
        sessionList.setSelectedIndex(0);
        return sessionList;
    }

    /**
     * The later of the agent's last-update time and the last use recorded by
     * this IDE; either may be missing.
     */
    static Instant lastUse(AcpSessionInfo info, Instant recorded) {
        Instant reported = parseTimestamp(info.updatedAt());
        if (reported == null) {
            return recorded;
        }
        return recorded == null || reported.isAfter(recorded) ? reported : recorded;
    }

    /** Most recent first; sessions without any time keep the agent's order, last. */
    static List<AcpSessionInfo> sortByLastUse(List<AcpSessionInfo> sessions, Map<AcpSessionInfo, Instant> lastUse) {
        List<AcpSessionInfo> sorted = new ArrayList<>(sessions);
        sorted.sort(Comparator.comparing((AcpSessionInfo si) -> lastUse.get(si),
                Comparator.nullsLast(Comparator.reverseOrder())));
        return sorted;
    }

    static Instant parseTimestamp(String iso) {
        if (iso == null || iso.isBlank()) {
            return null;
        }
        try {
            return OffsetDateTime.parse(iso).toInstant();
        } catch (DateTimeParseException ex) {
            try {
                return LocalDateTime.parse(iso).atZone(ZoneId.systemDefault()).toInstant();
            } catch (DateTimeParseException ex2) {
                return null;
            }
        }
    }

    /**
     * One line for the list: agents often derive titles from the whole first
     * prompt, so keep its first non-blank line, without Markdown heading marks.
     */
    static String shortTitle(String title, String fallback) {
        if (title != null) {
            for (String line : title.split("\\R")) { // NOI18N
                String text = line.strip().replaceFirst("^#+\\s*", "").strip(); // NOI18N
                if (!text.isEmpty()) {
                    return text.length() <= MAX_TITLE_CHARS ? text : text.substring(0, MAX_TITLE_CHARS - 1) + "\u2026";
                }
            }
        }
        return fallback;
    }

    static final class SessionListCellRenderer extends DefaultListCellRenderer {

        private static final DateTimeFormatter DISPLAY_FORMAT =
                DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT);

        private final Map<AcpSessionInfo, Instant> lastUse;

        SessionListCellRenderer(Map<AcpSessionInfo, Instant> lastUse) {
            this.lastUse = lastUse;
            HtmlUtils.plain(this); // the agent titles its sessions
        }

        @Override
        public Component getListCellRendererComponent(
                JList<?> list, Object value, int index,
                boolean isSelected, boolean cellHasFocus) {
            super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
            if (value instanceof AcpSessionInfo si) {
                Instant when = lastUse.get(si);
                String date = when == null ? Bundle.LBL_SessionNeverUsed()
                        : DISPLAY_FORMAT.format(when.atZone(ZoneId.systemDefault()));
                setText(Bundle.LBL_SessionEntry(date, shortTitle(si.title(), si.sessionId())));
                setToolTipText(HtmlUtils.plainTooltip(
                        si.title() != null && !si.title().isBlank() ? si.title() : si.sessionId()));
            }
            return this;
        }
    }
}
