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
package org.netbeans.modules.acp.mcp.options;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.EventQueue;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JFormattedTextField;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JSpinner;
import javax.swing.JTextField;
import javax.swing.SpinnerNumberModel;
import javax.swing.UIManager;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import org.netbeans.modules.acp.mcp.McpHttpEndpoint;
import org.netbeans.modules.acp.mcp.McpServerManager;
import org.openide.awt.Mnemonics;
import org.openide.util.NbBundle;

@NbBundle.Messages({
    "LBL_Host=&Host:",
    "LBL_FixedPort=Use a &fixed port:",
    "LBL_Path=&Path:",
    "LBL_Endpoint=Endpoint:",
    "LBL_Running=Running at:",
    "# {0} - host",
    "# {1} - path",
    "MSG_EndpointAnyPort=http://{0}:<any free port>{1}",
    "MSG_NotRunning=Not running",
    "# {0} - URL",
    "MSG_RunningElsewhere={0} (could not move to the saved endpoint)",
    "MSG_InvalidHost=The host must be an IP address of this machine, such as 127.0.0.1 or ::1, not a name.",
    "MSG_WildcardHost=The server never listens on every address (0.0.0.0, ::): give one address of this machine.",
    "MSG_InvalidPort=The port must be a number from 1 to 65535.",
    "MSG_InvalidPath=The path must start with / and contain only letters, digits and . _ ~ - between slashes.",
    "MSG_RemoteHost=Other machines can reach this address, and the session token travels unencrypted over HTTP: "
            + "use it on a trusted network only.",
    "BTN_Defaults=Restore &Defaults",
    "BTN_Retry=&Retry",
    "TIP_Retry=Tries again to move the server to the saved endpoint.",
    "TIP_Host=<html>The IP address the server listens on, also the host of the URL agents are given.<br>"
            + "Default: <b>127.0.0.1</b>, reachable from this machine only.<br>"
            + "Another address of this machine, such as a container bridge, makes the server reachable<br>"
            + "from that network, over plain HTTP. Host names, such as localhost, are refused,<br>"
            + "and so are <b>0.0.0.0</b> and <b>::</b>, every address.</html>",
    "TIP_FixedPort=<html>Unchecked (default): the server takes any free port when it starts.<br>"
            + "Checked: it always listens on this port, and does not start if the port is in use.</html>",
    "TIP_Path=<html>The path of the MCP endpoint in the URL.<br>Default: <b>/mcp</b>.</html>",
    "TIP_Endpoint=The URL agents are given when their session starts.",
    "TIP_Running=<html>The URL the server listens at now.<br>"
            + "When the endpoint changes, a running server restarts on it: agents connected over HTTP<br>"
            + "lose the IDE tools until their session starts again.</html>",
    "TIP_Defaults=Listen on 127.0.0.1, on any free port, at /mcp."
})
final class McpServerOptionsPanel extends JPanel {

    private static final int DEFAULT_FIXED_PORT = 8765;

    private final McpServerOptionsPanelController controller;
    // Package-private for the tests.
    final JTextField host = new JTextField(20);
    final JCheckBox fixedPort = new JCheckBox();
    final JSpinner port = new JSpinner(new SpinnerNumberModel(DEFAULT_FIXED_PORT, 1, 0xFFFF, 1));
    final JTextField path = new JTextField(20);
    final JLabel endpoint = new JLabel();
    final JLabel running = new JLabel();
    final JLabel error = new JLabel();
    final JButton defaults = new JButton();
    final JButton retry = new JButton();

    private McpHttpEndpoint stored = McpHttpEndpoint.DEFAULT;
    private boolean loading;

    McpServerOptionsPanel(McpServerOptionsPanelController controller) {
        this.controller = controller;
        setLayout(new GridBagLayout());
        setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
        port.setEditor(new JSpinner.NumberEditor(port, "#")); // NOI18N
        Mnemonics.setLocalizedText(fixedPort, Bundle.LBL_FixedPort());
        JLabel hostLabel = new JLabel();
        Mnemonics.setLocalizedText(hostLabel, Bundle.LBL_Host());
        hostLabel.setLabelFor(host);
        JLabel pathLabel = new JLabel();
        Mnemonics.setLocalizedText(pathLabel, Bundle.LBL_Path());
        pathLabel.setLabelFor(path);

        JLabel endpointLabel = new JLabel(Bundle.LBL_Endpoint());
        JLabel runningLabel = new JLabel(Bundle.LBL_Running());

        Mnemonics.setLocalizedText(defaults, Bundle.BTN_Defaults());
        defaults.addActionListener(e -> show(McpHttpEndpoint.DEFAULT));
        Mnemonics.setLocalizedText(retry, Bundle.BTN_Retry());
        retry.addActionListener(e -> retryMove());
        retry.setVisible(false);

        setToolTip(Bundle.TIP_Host(), hostLabel, host);
        setToolTip(Bundle.TIP_FixedPort(), fixedPort, port, portField());
        setToolTip(Bundle.TIP_Path(), pathLabel, path);
        setToolTip(Bundle.TIP_Endpoint(), endpointLabel, endpoint);
        setToolTip(Bundle.TIP_Running(), runningLabel, running);
        setToolTip(Bundle.TIP_Defaults(), defaults);
        setToolTip(Bundle.TIP_Retry(), retry);
        JPanel runningRow = new JPanel(new BorderLayout(8, 0));
        runningRow.setOpaque(false);
        runningRow.add(running, BorderLayout.CENTER);
        runningRow.add(retry, BorderLayout.LINE_END);

        int row = 0;
        add(hostLabel, constraints(0, row, false));
        add(host, constraints(1, row++, true));
        add(fixedPort, constraints(0, row, false));
        add(port, constraints(1, row++, false));
        add(pathLabel, constraints(0, row, false));
        add(path, constraints(1, row++, true));
        add(endpointLabel, constraints(0, row, false));
        add(endpoint, constraints(1, row++, true));
        add(runningLabel, constraints(0, row, false));
        add(runningRow, constraints(1, row++, true));
        GridBagConstraints wide = constraints(0, row++, true);
        wide.gridwidth = 2;
        add(error, wide);
        GridBagConstraints button = constraints(0, row++, false);
        button.gridwidth = 2;
        button.insets = new Insets(8, 0, 0, 0);
        add(defaults, button);
        GridBagConstraints filler = constraints(0, row, true);
        filler.gridwidth = 2;
        filler.weighty = 1;
        add(new JPanel(), filler);

        fixedPort.addActionListener(e -> changed());
        port.addChangeListener(e -> changed());
        DocumentListener documentListener = new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                changed();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                changed();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                changed();
            }
        };
        host.getDocument().addDocumentListener(documentListener);
        path.getDocument().addDocumentListener(documentListener);
        // The typed port counts before the spinner commits it, on focus lost.
        portField().getDocument().addDocumentListener(documentListener);
    }

    JFormattedTextField portField() {
        return ((JSpinner.DefaultEditor) port.getEditor()).getTextField();
    }

    /**
     * The port in the spinner's text, even if not yet committed, as when OK is
     * pressed while the spinner still has the focus.
     *
     * @return the port, or {@code null} if the text is not one
     */
    private Integer typedPort() {
        try {
            int value = Integer.parseInt(portField().getText().strip());
            return value >= 1 && value <= 0xFFFF ? value : null;
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private static void setToolTip(String text, JComponent... components) {
        for (JComponent component : components) {
            component.setToolTipText(text);
        }
    }

    private static GridBagConstraints constraints(int x, int y, boolean fill) {
        GridBagConstraints c = new GridBagConstraints();
        c.gridx = x;
        c.gridy = y;
        c.anchor = GridBagConstraints.LINE_START;
        c.insets = new Insets(0, 0, 4, 8);
        if (fill) {
            c.fill = GridBagConstraints.HORIZONTAL;
            c.weightx = 1;
        }
        return c;
    }

    void load() {
        stored = McpHttpEndpoint.load();
        refreshRunning();
        loading = true;
        try {
            show(stored);
        } finally {
            loading = false;
        }
        update();
    }

    private void show(McpHttpEndpoint endpoint) {
        boolean wasLoading = loading;
        loading = true;
        try {
            host.setText(endpoint.host());
            boolean fixed = endpoint.port() != McpHttpEndpoint.ANY_PORT;
            fixedPort.setSelected(fixed);
            port.setValue(fixed ? endpoint.port() : DEFAULT_FIXED_PORT);
            path.setText(endpoint.path());
        } finally {
            loading = wasLoading;
        }
        if (!wasLoading) {
            update();
            controller.changed();
        }
    }

    /**
     * Shows where the server runs, and the Retry button when it runs elsewhere
     * than at the saved endpoint. Neither getter waits for a server that starts
     * or stops: this runs on the EDT.
     */
    void refreshRunning() {
        McpServerManager manager = McpServerManager.getInstance();
        String url = manager.getHttpUrl();
        McpHttpEndpoint runningEndpoint = url == null ? null : manager.getHttpEndpoint();
        // After a failed move, the server went back to its former endpoint.
        boolean movePending = runningEndpoint != null && !runningEndpoint.equals(stored);
        if (url == null) {
            running.setText(Bundle.MSG_NotRunning());
        } else {
            running.setText(movePending ? Bundle.MSG_RunningElsewhere(url) : url);
        }
        retry.setVisible(movePending);
        retry.setEnabled(true);
    }

    /** Moves the server to the saved endpoint, off the EDT: restarting it waits for its workers. */
    private void retryMove() {
        retry.setEnabled(false);
        McpServerOptionsPanelController.RP.post(() -> {
            try {
                McpServerManager.getInstance().applyHttpEndpoint();
            } finally {
                // Enables Retry again, whatever happened.
                EventQueue.invokeLater(this::refreshRunning);
            }
        });
    }

    /**
     * Stores the endpoint, if valid and changed.
     *
     * @return whether it changed
     */
    boolean store() {
        McpHttpEndpoint current = current();
        if (current == null || current.equals(stored)) {
            return false;
        }
        current.store();
        stored = current;
        return true;
    }

    boolean valid() {
        return current() != null;
    }

    boolean modified() {
        McpHttpEndpoint current = current();
        return current == null || !current.equals(stored);
    }

    /** @return the endpoint the panel shows, or {@code null} if it is invalid */
    private McpHttpEndpoint current() {
        return problem() != null ? null : new McpHttpEndpoint(host.getText(),
                fixedPort.isSelected() ? typedPort() : McpHttpEndpoint.ANY_PORT, path.getText());
    }

    /** @return what makes the panel's endpoint invalid, or {@code null} if it is valid */
    private String problem() {
        if (McpHttpEndpoint.isWildcardHost(host.getText())) {
            return Bundle.MSG_WildcardHost();
        }
        if (!McpHttpEndpoint.isValidHost(host.getText())) {
            return Bundle.MSG_InvalidHost();
        }
        if (fixedPort.isSelected() && typedPort() == null) {
            return Bundle.MSG_InvalidPort();
        }
        if (!McpHttpEndpoint.isValidPath(path.getText())) {
            return Bundle.MSG_InvalidPath();
        }
        return null;
    }

    private static Color errorColor() {
        Color c = UIManager.getColor("nb.errorForeground"); // NOI18N
        return c != null ? c : Color.RED;
    }

    private static Color warningColor() {
        Color c = UIManager.getColor("nb.warningForeground"); // NOI18N
        return c != null ? c : errorColor();
    }

    private void changed() {
        if (loading) {
            return;
        }
        update();
        controller.changed();
    }

    private void update() {
        port.setEnabled(fixedPort.isSelected());
        McpHttpEndpoint current = current();
        if (current == null) {
            endpoint.setText(" "); // NOI18N
            error.setForeground(errorColor());
            error.setText(problem());
        } else {
            endpoint.setText(current.port() == McpHttpEndpoint.ANY_PORT
                    ? Bundle.MSG_EndpointAnyPort(current.urlHost(), current.path())
                    : current.url(current.port()));
            if (current.isLoopback()) {
                error.setText(" "); // NOI18N
            } else {
                error.setForeground(warningColor());
                error.setText(Bundle.MSG_RemoteHost());
            }
        }
    }
}
