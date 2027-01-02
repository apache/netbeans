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

import java.awt.Component;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.event.ItemEvent;
import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.DefaultListCellRenderer;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JEditorPane;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.UIManager;
import javax.swing.event.HyperlinkEvent;
import org.netbeans.modules.acp.api.AcpAgentDescriptor.McpTransport;
import org.netbeans.modules.acp.api.AcpAgentDescriptor.TransportType;
import org.netbeans.modules.acp.api.AcpAgentDescriptor;
import org.netbeans.modules.acp.api.AcpConnection;
import org.netbeans.modules.acp.mcp.spi.McpToolProvider;
import org.netbeans.modules.acp.mcp.spi.McpToolRegistry;
import org.netbeans.modules.acp.ui.HtmlUtils;
import org.openide.DialogDisplayer;
import org.openide.NotifyDescriptor;
import org.openide.awt.HtmlBrowser;
import org.openide.util.NbBundle;

@NbBundle.Messages({
    "LBL_AgentName=Name:",
    "LBL_Transport=Transport:",
    "LBL_Command=Command:",
    "LBL_Url=URL:",
    "TIP_Url=wss://host[:port]/path, or ws:// to this machine only (localhost, 127.0.0.1, ::1)",
    "LBL_WorkingDir=Working Directory:",
    "MSG_InvalidWorkingDir=Select an existing directory using an absolute path.",
    "LBL_EnvVars=Environment Variables:",
    "LBL_EnvVarsHint=(one KEY=VALUE per line; values are passed literally)",
    "MSG_InvalidEnvironment=Environment variables must use KEY=VALUE, one per line.",
    "# {0} - name of the duplicated environment variable",
    "MSG_DuplicateEnvironment=Duplicate environment variable: {0}",
    "# {0} - comma-separated names of the variables containing references",
    "MSG_EnvironmentReferences=The values for these variables contain references that will be passed literally: {0}\n\nUse explicit values if expansion is needed. Save these literal values?",
    "TTL_EnvironmentReferences=Environment Variables",
    "LBL_Browse=Browse...",
    "LBL_CommandPrefix=Command Prefix:",
    "LBL_Tools=Exposed Tools:",
    "LBL_McpTransport=Tools Transport:",
    "LBL_McpTransport_AUTO=Automatic (HTTP if the agent supports it, otherwise stdio)",
    "LBL_McpTransport_HTTP=HTTP (local port)",
    "LBL_McpTransport_STDIO=Stdio (proxy started by the agent, no network)",
    "TIP_McpTransport=How the agent reaches the IDE tools. Stdio works for every agent, also in a sandbox without network:"
            + " the agent starts a small proxy with the IDE's JDK, which talks to the IDE over a local socket.",
    "# {0} - the JDK of the IDE, HTML-escaped",
    "HTML_McpTransportInfo=<html><body>"
            + "<p>The agent runs in its own process and reaches the IDE tools as an MCP server:"
            + " over HTTP, or over stdio through a small proxy that the agent starts.</p>"
            + "<p><b>HTTP</b> listens on 127.0.0.1, on any free port, unless Options &gt; Miscellaneous &gt; MCP Server"
            + " sets another address of this machine, a fixed port or another path."
            + " It never listens on every address (0.0.0.0).</p>"
            + "<p><b>Sandboxed agents:</b> with stdio, the agent runs the proxy with the JDK of the IDE,"
            + " <code>{0}</code>. The proxy and its socket are both in <code>~/.netbeans-mcp/ide</code>"
            + " (<code>-Dnetbeans.mcp.ide.dir</code> or <code>NETBEANS_MCP_IDE_DIR</code> sets another folder)."
            + " The sandbox has to expose that folder, read-only is enough, and the JDK."
            + " With HTTP, it has to allow connections to the address of the MCP server, 127.0.0.1 by default."
            + " In a container, 127.0.0.1 is the container itself: set the host to an address of this machine"
            + " that the container reaches, such as the gateway of its network.</p>"
            + "<p>Agents and the protocol: <a href=\"https://agentclientprotocol.com/\">agentclientprotocol.com</a></p>"
            + "</body></html>"
})
public final class AcpAgentConfigPanel extends JPanel {

    /** Width of the information text, in characters: wider text would widen the dialog. */
    private static final int INFO_COLUMNS = 60;

    private final JTextField nameField;
    private final JComboBox<TransportType> transportCombo;
    private final JTextField commandField;
    private final JLabel commandLabel;
    private final JTextField urlField;
    private final JLabel urlLabel;
    private final JTextField workingDirField;
    private final JLabel workingDirLabel;
    private final JButton browseButton;
    private final JTextArea envVarsArea;
    private final JLabel envVarsLabel;
    private final JTextField commandPrefixField;
    private final JComboBox<McpTransport> mcpTransportCombo;
    private final List<JCheckBox> toolCheckBoxes = new ArrayList<>();

    public AcpAgentConfigPanel() {
        this(null);
    }

    public AcpAgentConfigPanel(AcpAgentDescriptor existing) {
        setLayout(new GridBagLayout());
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(4, 4, 4, 4);
        gbc.anchor = GridBagConstraints.WEST;

        int row = 0;

        // Name
        gbc.gridx = 0;
        gbc.gridy = row;
        gbc.fill = GridBagConstraints.NONE;
        gbc.weightx = 0;
        add(new JLabel(Bundle.LBL_AgentName()), gbc);
        nameField = new JTextField(25);
        gbc.gridx = 1;
        gbc.gridwidth = 2;
        gbc.fill = GridBagConstraints.HORIZONTAL;
        gbc.weightx = 1.0;
        add(nameField, gbc);

        // Transport
        row++;
        gbc.gridx = 0;
        gbc.gridy = row;
        gbc.gridwidth = 1;
        gbc.fill = GridBagConstraints.NONE;
        gbc.weightx = 0;
        add(new JLabel(Bundle.LBL_Transport()), gbc);
        transportCombo = new JComboBox<>(TransportType.values());
        gbc.gridx = 1;
        gbc.gridwidth = 2;
        gbc.fill = GridBagConstraints.HORIZONTAL;
        gbc.weightx = 1.0;
        add(transportCombo, gbc);

        // Command Prefix
        row++;
        gbc.gridx = 0;
        gbc.gridy = row;
        gbc.gridwidth = 1;
        gbc.fill = GridBagConstraints.NONE;
        gbc.weightx = 0;
        add(new JLabel(Bundle.LBL_CommandPrefix()), gbc);
        commandPrefixField = new JTextField(3);
        commandPrefixField.setText(AcpAgentDescriptor.DEFAULT_COMMAND_PREFIX);
        gbc.gridx = 1;
        gbc.gridwidth = 2;
        gbc.fill = GridBagConstraints.NONE;
        gbc.weightx = 0;
        add(commandPrefixField, gbc);

        // Command (for STDIO)
        row++;
        gbc.gridx = 0;
        gbc.gridy = row;
        gbc.gridwidth = 1;
        gbc.fill = GridBagConstraints.NONE;
        gbc.weightx = 0;
        commandLabel = new JLabel(Bundle.LBL_Command());
        add(commandLabel, gbc);
        commandField = new JTextField(25);
        gbc.gridx = 1;
        gbc.gridwidth = 2;
        gbc.fill = GridBagConstraints.HORIZONTAL;
        gbc.weightx = 1.0;
        add(commandField, gbc);

        // URL (for WEBSOCKET)
        row++;
        gbc.gridx = 0;
        gbc.gridy = row;
        gbc.gridwidth = 1;
        gbc.fill = GridBagConstraints.NONE;
        gbc.weightx = 0;
        urlLabel = new JLabel(Bundle.LBL_Url());
        add(urlLabel, gbc);
        urlField = new JTextField(25);
        urlField.setToolTipText(Bundle.TIP_Url());
        gbc.gridx = 1;
        gbc.gridwidth = 2;
        gbc.fill = GridBagConstraints.HORIZONTAL;
        gbc.weightx = 1.0;
        add(urlField, gbc);

        // Working Directory
        row++;
        gbc.gridx = 0;
        gbc.gridy = row;
        gbc.gridwidth = 1;
        gbc.fill = GridBagConstraints.NONE;
        gbc.weightx = 0;
        workingDirLabel = new JLabel(Bundle.LBL_WorkingDir());
        add(workingDirLabel, gbc);
        workingDirField = new JTextField(20);
        gbc.gridx = 1;
        gbc.gridwidth = 1;
        gbc.fill = GridBagConstraints.HORIZONTAL;
        gbc.weightx = 1.0;
        add(workingDirField, gbc);
        browseButton = new JButton(Bundle.LBL_Browse());
        browseButton.addActionListener(e -> browseWorkingDir());
        gbc.gridx = 2;
        gbc.gridwidth = 1;
        gbc.fill = GridBagConstraints.NONE;
        gbc.weightx = 0;
        add(browseButton, gbc);

        // Environment Variables
        row++;
        gbc.gridx = 0;
        gbc.gridy = row;
        gbc.gridwidth = 1;
        gbc.fill = GridBagConstraints.NONE;
        gbc.weightx = 0;
        gbc.anchor = GridBagConstraints.NORTHWEST;
        envVarsLabel = new JLabel(Bundle.LBL_EnvVars());
        add(envVarsLabel, gbc);
        envVarsArea = new JTextArea(4, 25);
        envVarsArea.setToolTipText(Bundle.LBL_EnvVarsHint());
        JScrollPane envScroll = new JScrollPane(envVarsArea);
        gbc.gridx = 1;
        gbc.gridwidth = 2;
        gbc.fill = GridBagConstraints.BOTH;
        gbc.weightx = 1.0;
        gbc.weighty = 1.0;
        add(envScroll, gbc);
        row++;
        gbc.gridx = 1;
        gbc.gridy = row;
        gbc.gridwidth = 2;
        gbc.fill = GridBagConstraints.NONE;
        gbc.weightx = 0;
        gbc.weighty = 0;
        gbc.anchor = GridBagConstraints.WEST;
        add(new JLabel(Bundle.LBL_EnvVarsHint()), gbc);

        // Tools transport
        row++;
        gbc.gridx = 0;
        gbc.gridy = row;
        gbc.gridwidth = 1;
        gbc.fill = GridBagConstraints.NONE;
        gbc.weightx = 0;
        gbc.weighty = 0;
        gbc.anchor = GridBagConstraints.WEST;
        JLabel mcpTransportLabel = new JLabel(Bundle.LBL_McpTransport());
        add(mcpTransportLabel, gbc);
        mcpTransportCombo = new JComboBox<>(McpTransport.values());
        mcpTransportCombo.setRenderer(new McpTransportRenderer());
        mcpTransportCombo.setToolTipText(Bundle.TIP_McpTransport());
        mcpTransportLabel.setLabelFor(mcpTransportCombo);
        gbc.gridx = 1;
        gbc.gridwidth = 2;
        gbc.fill = GridBagConstraints.HORIZONTAL;
        gbc.weightx = 1.0;
        add(mcpTransportCombo, gbc);
        row++;
        gbc.gridy = row;
        add(createTransportInfo(), gbc);

        // Tools
        row++;
        gbc.gridx = 0;
        gbc.gridy = row;
        gbc.gridwidth = 1;
        gbc.fill = GridBagConstraints.NONE;
        gbc.weightx = 0;
        gbc.anchor = GridBagConstraints.NORTHWEST;
        add(new JLabel(Bundle.LBL_Tools()), gbc);
        JPanel toolsPanel = new JPanel();
        toolsPanel.setLayout(new BoxLayout(toolsPanel, BoxLayout.Y_AXIS));
        McpToolRegistry registry = McpToolRegistry.getInstance();
        Set<String> existingEnabled = existing != null ? existing.getEnabledTools() : null;
        Map<String, List<McpToolProvider.McpToolDefinition>> toolsByProvider =
                registry.getToolsByProvider();
        for (Map.Entry<String, List<McpToolProvider.McpToolDefinition>> group
                : toolsByProvider.entrySet()) {
            JLabel groupLabel = HtmlUtils.plain(new JLabel(group.getKey()));
            groupLabel.setFont(groupLabel.getFont().deriveFont(Font.BOLD));
            groupLabel.setBorder(BorderFactory.createEmptyBorder(4, 0, 2, 0));
            toolsPanel.add(groupLabel);
            for (McpToolProvider.McpToolDefinition tool : group.getValue()) {
                JCheckBox cb = HtmlUtils.plain(new JCheckBox(tool.name()));
                cb.setToolTipText(HtmlUtils.plainTooltip(tool.description()));
                cb.setSelected(AcpTools.isEnabled(registry, existingEnabled, tool.name()));
                toolCheckBoxes.add(cb);
                toolsPanel.add(cb);
            }
        }
        JScrollPane toolsScroll = new JScrollPane(toolsPanel);
        toolsScroll.setPreferredSize(new Dimension(0, 120));
        gbc.gridx = 1;
        gbc.gridwidth = 2;
        gbc.fill = GridBagConstraints.BOTH;
        gbc.weightx = 1.0;
        gbc.weighty = 1.0;
        add(toolsScroll, gbc);

        transportCombo.addItemListener(e -> {
            if (e.getStateChange() == ItemEvent.SELECTED) {
                updateTransportVisibility();
            }
        });

        if (existing != null) {
            nameField.setText(existing.getName());
            nameField.setEditable(false);
            transportCombo.setSelectedItem(existing.getTransportType());
            if (!existing.getCommand().isEmpty()) {
                commandField.setText(String.join(" ", existing.getCommand()));
            }
            urlField.setText(existing.getUrl() != null ? existing.getUrl() : "");
            workingDirField.setText(existing.getWorkingDirectory() != null ? existing.getWorkingDirectory() : "");
            StringBuilder envText = new StringBuilder();
            for (Map.Entry<String, String> entry : existing.getEnvironmentVariables().entrySet()) {
                envText.append(entry.getKey()).append('=').append(entry.getValue()).append('\n');
            }
            envVarsArea.setText(envText.toString().trim());
            commandPrefixField.setText(existing.getCommandPrefix());
            mcpTransportCombo.setSelectedItem(existing.getMcpTransport());
        }

        updateTransportVisibility();
    }

    /** Explains the tools transports and what a sandbox must expose; links open in the IDE's browser. */
    static JEditorPane createTransportInfo() {
        JEditorPane info = new JEditorPane("text/html", // NOI18N
                Bundle.HTML_McpTransportInfo(escapeHtml(System.getProperty("java.home")))); // NOI18N
        info.putClientProperty(JEditorPane.HONOR_DISPLAY_PROPERTIES, Boolean.TRUE);
        info.setFont(UIManager.getFont("Label.font")); // NOI18N
        info.setEditable(false);
        info.setOpaque(false);
        info.setBorder(BorderFactory.createEmptyBorder());
        info.addHyperlinkListener(e -> {
            if (e.getEventType() == HyperlinkEvent.EventType.ACTIVATED && e.getURL() != null) {
                HtmlBrowser.URLDisplayer.getDefault().showURL(e.getURL());
            }
        });
        // Unwrapped, HTML is as wide as its longest paragraph: wrap it at a fixed width.
        int width = info.getFontMetrics(info.getFont()).charWidth('n') * INFO_COLUMNS;
        info.setSize(width, Short.MAX_VALUE);
        info.setPreferredSize(new Dimension(width, info.getPreferredSize().height));
        return info;
    }

    private static String escapeHtml(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;"); // NOI18N
    }

    private void updateTransportVisibility() {
        boolean stdio = transportCombo.getSelectedItem() == TransportType.STDIO;
        commandLabel.setVisible(stdio);
        commandField.setVisible(stdio);
        workingDirLabel.setVisible(stdio);
        workingDirField.setVisible(stdio);
        browseButton.setVisible(stdio);
        urlLabel.setVisible(!stdio);
        urlField.setVisible(!stdio);
    }

    private void browseWorkingDir() {
        JFileChooser chooser = new JFileChooser();
        chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        String current = workingDirField.getText().trim();
        if (!current.isEmpty()) {
            File dir = new File(current);
            if (dir.isDirectory()) {
                chooser.setCurrentDirectory(dir);
            }
        }
        if (chooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
            workingDirField.setText(chooser.getSelectedFile().getAbsolutePath());
        }
    }

    public AcpAgentDescriptor buildDescriptor() {
        String name = nameField.getText().trim();
        if (name.isEmpty()) {
            return null;
        }
        TransportType transport = (TransportType) transportCombo.getSelectedItem();
        AcpAgentDescriptor.Builder builder = new AcpAgentDescriptor.Builder(name, transport);

        if (transport == TransportType.STDIO) {
            String cmd = commandField.getText().trim();
            if (cmd.isEmpty()) {
                return null;
            }
            builder.command(Arrays.asList(cmd.split("\\s+")));
            String workDir = workingDirField.getText().trim();
            if (!workDir.isEmpty()) {
                File directory = new File(workDir);
                if (!directory.isAbsolute() || !directory.isDirectory()) {
                    DialogDisplayer.getDefault().notify(new NotifyDescriptor.Message(
                            Bundle.MSG_InvalidWorkingDir(), NotifyDescriptor.ERROR_MESSAGE));
                    return null;
                }
                builder.workingDirectory(directory.getAbsolutePath());
            }
        } else {
            String url = urlField.getText().trim();
            if (url.isEmpty()) {
                return null;
            }
            try {
                AcpConnection.validateWebSocketUrl(url);
            } catch (IllegalArgumentException ex) {
                DialogDisplayer.getDefault().notify(
                        new NotifyDescriptor.Message(ex.getMessage(), NotifyDescriptor.ERROR_MESSAGE));
                return null;
            }
            builder.url(url);
        }

        String envText = envVarsArea.getText().trim();
        if (!envText.isEmpty()) {
            Map<String, String> envVars = new LinkedHashMap<>();
            for (String line : envText.split("\n")) {
                line = line.trim();
                if (line.isEmpty()) {
                    continue;
                }
                int eqIdx = line.indexOf('=');
                if (eqIdx <= 0) {
                    DialogDisplayer.getDefault().notify(new NotifyDescriptor.Message(
                            Bundle.MSG_InvalidEnvironment(),
                            NotifyDescriptor.ERROR_MESSAGE));
                    return null;
                }
                String key = line.substring(0, eqIdx).trim();
                if (envVars.putIfAbsent(key, line.substring(eqIdx + 1)) != null) {
                    DialogDisplayer.getDefault().notify(new NotifyDescriptor.Message(
                            Bundle.MSG_DuplicateEnvironment(key), NotifyDescriptor.ERROR_MESSAGE));
                    return null;
                }
            }
            if (!envVars.isEmpty()) {
                try {
                    AcpConnection.validateEnvironment(envVars);
                } catch (IllegalArgumentException ex) {
                    DialogDisplayer.getDefault().notify(
                            new NotifyDescriptor.Message(ex.getMessage(), NotifyDescriptor.ERROR_MESSAGE));
                    return null;
                }
                List<String> references = AcpConnection.environmentReferences(envVars);
                if (!references.isEmpty()) {
                    NotifyDescriptor.Confirmation confirmation = new NotifyDescriptor.Confirmation(
                            Bundle.MSG_EnvironmentReferences(String.join(", ", references)),
                            Bundle.TTL_EnvironmentReferences(), NotifyDescriptor.YES_NO_OPTION,
                            NotifyDescriptor.WARNING_MESSAGE);
                    if (DialogDisplayer.getDefault().notify(confirmation) != NotifyDescriptor.YES_OPTION) {
                        return null;
                    }
                }
                builder.environmentVariables(envVars);
            }
        }

        Set<String> enabledTools = new LinkedHashSet<>();
        for (JCheckBox cb : toolCheckBoxes) {
            if (cb.isSelected()) {
                enabledTools.add(cb.getText());
            }
        }
        builder.enabledTools(enabledTools);
        builder.mcpTransport((McpTransport) mcpTransportCombo.getSelectedItem());

        String prefix = commandPrefixField.getText().trim();
        if (!prefix.isEmpty()) {
            builder.commandPrefix(prefix);
        }

        return builder.build();
    }

    private static final class McpTransportRenderer extends DefaultListCellRenderer {

        private static final long serialVersionUID = 1L;

        @Override
        public Component getListCellRendererComponent(JList<?> list, Object value, int index,
                boolean isSelected, boolean cellHasFocus) {
            String text = value instanceof McpTransport transport ? switch (transport) {
                case AUTO -> Bundle.LBL_McpTransport_AUTO();
                case HTTP -> Bundle.LBL_McpTransport_HTTP();
                case STDIO -> Bundle.LBL_McpTransport_STDIO();
            } : String.valueOf(value);
            return super.getListCellRendererComponent(list, text, index, isSelected, cellHasFocus);
        }
    }
}
