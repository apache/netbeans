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
package org.netbeans.modules.acp.ui;

import com.agentclientprotocol.sdk.spec.AcpSchema;
import java.awt.BorderLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.event.ItemEvent;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import javax.swing.BorderFactory;
import javax.swing.ButtonGroup;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JRadioButton;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.UIManager;
import org.openide.DialogDescriptor;
import org.openide.DialogDisplayer;
import org.openide.NotifyDescriptor;
import org.openide.util.NbBundle;

/**
 * Shows a permission dialog when an ACP agent requests permission
 * to perform a tool call.
 */
@NbBundle.Messages({
    "TTL_PermissionRequest=Agent Permission Request",
    "LBL_ToolName=Tool:",
    "LBL_ToolTitle=Action:",
    "LBL_ChooseOption=Choose an option:",
    "LBL_Details=Details",
    "LBL_AllowOnce=allows this call",
    "LBL_AllowAlways=allows this call and the next ones",
    "LBL_RejectOnce=rejects this call",
    "LBL_RejectAlways=rejects this call and the next ones",
    "# {0} - the agent's own kind of option",
    "LBL_OtherKind=kind: {0}",
    "LBL_Files=Files:",
    "LBL_Changes=Changes:",
    "# {0} - the terminal id",
    "LBL_Terminal=Runs in terminal {0}",
    "LBL_Input=Input:",
    "# {0} - the number of characters left out",
    "LBL_Truncated=\u2026 ({0} more characters)"
})
public final class AcpPermissionDialog {

    /** The most characters of the details shown for one part of a tool call. */
    private static final int MAX_DETAIL = 4000;

    private AcpPermissionDialog() {
    }

    /**
     * Asks the user to choose one of the agent's options. Remembering a choice
     * is left to the agent: its "allow always" option is listed like any other.
     *
     * @return the selected option, or a cancellation
     */
    public static AcpSchema.RequestPermissionResponse showPermissionRequest(
            AcpSchema.RequestPermissionRequest request) {
        return showPermissionRequest(request, () -> false);
    }

    /**
     * Asks the user to choose one of the agent's options. Nothing is selected
     * at first: the user picks one. Called off the event thread, the caller is
     * released with a cancellation, and the dialog closed, once {@code ended}
     * says that the agent went away.
     *
     * @param ended whether the request no longer needs an answer
     * @return the selected option, or a cancellation
     */
    public static AcpSchema.RequestPermissionResponse showPermissionRequest(
            AcpSchema.RequestPermissionRequest request, BooleanSupplier ended) {
        List<AcpSchema.PermissionOption> options = request.options();
        if (options == null || options.isEmpty()) {
            return cancelled();
        }
        return AcpDialogs.ask(showing -> ask(request, showing), ended, cancelled());
    }

    /** Shows the dialog, on the event thread. */
    private static AcpSchema.RequestPermissionResponse ask(AcpSchema.RequestPermissionRequest request,
            Consumer<JComponent> showing) {
        AcpSchema.ToolCallUpdate toolCall = request.toolCall();
        List<AcpSchema.PermissionOption> options = request.options();
        JPanel panel = new JPanel(new BorderLayout(12, 8));
        panel.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));

        JPanel headerPanel = new JPanel(new BorderLayout(10, 0));
        JLabel iconLabel = new JLabel(UIManager.getIcon("OptionPane.informationIcon"));
        iconLabel.setVerticalAlignment(JLabel.TOP);
        headerPanel.add(iconLabel, BorderLayout.WEST);

        JPanel infoPanel = new JPanel(new GridBagLayout());
        String displayName = toolCall != null ? toolCall.name() : null;
        if (displayName == null && toolCall != null) {
            displayName = toolCall.title();
        }
        if (displayName != null) {
            JLabel name = new JLabel(displayName);
            name.setFont(name.getFont().deriveFont(java.awt.Font.BOLD));
            addRow(infoPanel, 0, new JLabel(Bundle.LBL_ToolName()), HtmlUtils.plain(name));
        }
        if (toolCall != null && toolCall.title() != null) {
            addRow(infoPanel, 1, new JLabel(Bundle.LBL_ToolTitle()), HtmlUtils.plain(new JLabel(toolCall.title())));
        }
        headerPanel.add(infoPanel, BorderLayout.CENTER);
        panel.add(headerPanel, BorderLayout.NORTH);

        String details = details(toolCall);
        if (details != null) {
            JTextArea detailsArea = new JTextArea(details, 8, 60);
            detailsArea.setEditable(false);
            detailsArea.setLineWrap(true);
            detailsArea.setWrapStyleWord(true);
            detailsArea.setCaretPosition(0);
            JScrollPane sp = new JScrollPane(detailsArea);
            sp.setBorder(BorderFactory.createTitledBorder(Bundle.LBL_Details()));
            panel.add(sp, BorderLayout.CENTER);
        }

        JPanel optionsPanel = new JPanel(new GridBagLayout());
        optionsPanel.setBorder(BorderFactory.createTitledBorder(Bundle.LBL_ChooseOption()));
        DialogDescriptor dd = new DialogDescriptor(panel, Bundle.TTL_PermissionRequest());
        // OK stays disabled until the user picks an option: none is chosen for them.
        dd.setValid(false);
        ButtonGroup group = new ButtonGroup();
        List<JRadioButton> buttons = new ArrayList<>();
        for (int i = 0; i < options.size(); i++) {
            AcpSchema.PermissionOption option = options.get(i);
            // The agent names its options: the kind says what an option really does.
            JRadioButton button = HtmlUtils.plain(new JRadioButton(
                    option.name() != null ? option.name() : option.optionId()));
            button.addItemListener(e -> {
                if (e.getStateChange() == ItemEvent.SELECTED) {
                    dd.setValid(true);
                }
            });
            group.add(button);
            buttons.add(button);
            JLabel kind = HtmlUtils.plain(new JLabel(describe(option.kind())));
            kind.setEnabled(false);
            addRow(optionsPanel, i, button, kind);
        }
        panel.add(optionsPanel, BorderLayout.SOUTH);

        showing.accept(panel);
        Object choice = DialogDisplayer.getDefault().notify(dd);
        if (choice == NotifyDescriptor.OK_OPTION) {
            for (int i = 0; i < buttons.size(); i++) {
                if (buttons.get(i).isSelected()) {
                    return new AcpSchema.RequestPermissionResponse(
                            new AcpSchema.PermissionSelected(options.get(i).optionId()));
                }
            }
        }
        return cancelled();
    }

    private static void addRow(JPanel panel, int row, JComponent left, JComponent right) {
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.gridy = row;
        gbc.anchor = GridBagConstraints.WEST;
        gbc.insets = new Insets(2, 4, 2, 8);
        panel.add(left, gbc);
        gbc.weightx = 1.0;
        gbc.fill = GridBagConstraints.HORIZONTAL;
        panel.add(right, gbc);
    }

    /** What an option does, whatever the agent calls it. */
    static String describe(AcpSchema.PermissionOptionKind kind) {
        if (kind == null) {
            return Bundle.LBL_OtherKind("?"); // NOI18N
        }
        if (AcpSchema.PermissionOptionKind.ALLOW_ONCE.equals(kind)) {
            return Bundle.LBL_AllowOnce();
        }
        if (AcpSchema.PermissionOptionKind.ALLOW_ALWAYS.equals(kind)) {
            return Bundle.LBL_AllowAlways();
        }
        if (AcpSchema.PermissionOptionKind.REJECT_ONCE.equals(kind)) {
            return Bundle.LBL_RejectOnce();
        }
        if (AcpSchema.PermissionOptionKind.REJECT_ALWAYS.equals(kind)) {
            return Bundle.LBL_RejectAlways();
        }
        return Bundle.LBL_OtherKind(kind.value());
    }

    /**
     * What the tool call would do: the files it names, the changes and
     * commands it carries, and its input.
     *
     * @return the text, or {@code null} if there is nothing to show
     */
    static String details(AcpSchema.ToolCallUpdate toolCall) {
        if (toolCall == null) {
            return null;
        }
        List<String> sections = new ArrayList<>();
        if (toolCall.locations() != null && !toolCall.locations().isEmpty()) {
            StringBuilder files = new StringBuilder(Bundle.LBL_Files());
            for (AcpSchema.ToolCallLocation location : toolCall.locations()) {
                files.append("\n  ").append(location.path()); // NOI18N
                if (location.line() != null) {
                    files.append(':').append(location.line());
                }
            }
            sections.add(files.toString());
        }
        if (toolCall.content() != null) {
            List<String> changes = new ArrayList<>();
            for (AcpSchema.ToolCallContent content : toolCall.content()) {
                if (content instanceof AcpSchema.ToolCallDiff diff) {
                    changes.add(diff.path() + "\n" + truncate(diff.newText())); // NOI18N
                } else if (content instanceof AcpSchema.ToolCallTerminal terminal) {
                    changes.add(Bundle.LBL_Terminal(terminal.terminalId()));
                } else if (content instanceof AcpSchema.ToolCallContentBlock block
                        && block.content() instanceof AcpSchema.TextContent text) {
                    changes.add(truncate(text.text()));
                }
            }
            if (!changes.isEmpty()) {
                sections.add(Bundle.LBL_Changes() + "\n" + String.join("\n\n", changes)); // NOI18N
            }
        }
        if (!isEmptyInput(toolCall.rawInput())) {
            String input = truncate(toolCall.rawInput().toString());
            sections.add(sections.isEmpty() ? input : Bundle.LBL_Input() + "\n" + input); // NOI18N
        }
        return sections.isEmpty() ? null : String.join("\n\n", sections); // NOI18N
    }

    private static String truncate(String text) {
        if (text == null || text.length() <= MAX_DETAIL) {
            return text == null ? "" : text; // NOI18N
        }
        return text.substring(0, MAX_DETAIL) + Bundle.LBL_Truncated(Integer.toString(text.length() - MAX_DETAIL));
    }

    /** Whether the input says nothing worth showing: missing, blank, or an empty object or array. */
    static boolean isEmptyInput(Object rawInput) {
        if (rawInput == null) {
            return true;
        }
        if (rawInput instanceof Map<?, ?> map) {
            return map.isEmpty();
        }
        if (rawInput instanceof Collection<?> collection) {
            return collection.isEmpty();
        }
        String compact = rawInput.toString().replaceAll("\\s+", ""); // NOI18N
        return compact.isEmpty() || "{}".equals(compact) || "[]".equals(compact); // NOI18N
    }

    private static AcpSchema.RequestPermissionResponse cancelled() {
        return new AcpSchema.RequestPermissionResponse(new AcpSchema.PermissionCancelled());
    }
}
