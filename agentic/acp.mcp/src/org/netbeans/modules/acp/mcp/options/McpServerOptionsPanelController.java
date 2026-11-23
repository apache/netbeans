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

import java.beans.PropertyChangeListener;
import java.beans.PropertyChangeSupport;
import javax.swing.JComponent;
import org.netbeans.modules.acp.mcp.McpServerManager;
import org.netbeans.spi.options.OptionsPanelController;
import org.openide.util.HelpCtx;
import org.openide.util.Lookup;
import org.openide.util.NbBundle;
import org.openide.util.RequestProcessor;

@OptionsPanelController.SubRegistration(
        location = "Advanced",
        id = "AcpMcpServer",
        displayName = "#McpServerOptions_DisplayName",
        keywords = "#McpServerOptions_Keywords",
        keywordsCategory = "Advanced/AcpMcpServer"
)
@NbBundle.Messages({
    "McpServerOptions_DisplayName=MCP Server",
    "McpServerOptions_Keywords=mcp server http port path endpoint acp agent tools"
})
public final class McpServerOptionsPanelController extends OptionsPanelController {

    static final RequestProcessor RP = new RequestProcessor(McpServerOptionsPanelController.class);

    private final PropertyChangeSupport pcs = new PropertyChangeSupport(this);
    private McpServerOptionsPanel panel;

    @Override
    public void update() {
        getPanel().load();
    }

    @Override
    public void applyChanges() {
        // Only when the user changed this panel: Options calls every loaded
        // panel on OK, and a failed move is retried with the panel's Retry button.
        if (getPanel().store()) {
            // Restarting the server waits for its workers: keep it off the EDT.
            RP.post(() -> McpServerManager.getInstance().applyHttpEndpoint());
        }
    }

    @Override
    public void cancel() {
        // The panel reloads the stored endpoint on the next update()
    }

    @Override
    public boolean isValid() {
        return getPanel().valid();
    }

    @Override
    public boolean isChanged() {
        return getPanel().modified();
    }

    @Override
    public HelpCtx getHelpCtx() {
        return null;
    }

    @Override
    public JComponent getComponent(Lookup masterLookup) {
        return getPanel();
    }

    @Override
    public void addPropertyChangeListener(PropertyChangeListener l) {
        pcs.addPropertyChangeListener(l);
    }

    @Override
    public void removePropertyChangeListener(PropertyChangeListener l) {
        pcs.removePropertyChangeListener(l);
    }

    private McpServerOptionsPanel getPanel() {
        if (panel == null) {
            panel = new McpServerOptionsPanel(this);
        }
        return panel;
    }

    void changed() {
        pcs.firePropertyChange(OptionsPanelController.PROP_CHANGED, null, null);
        pcs.firePropertyChange(OptionsPanelController.PROP_VALID, null, null);
    }
}
