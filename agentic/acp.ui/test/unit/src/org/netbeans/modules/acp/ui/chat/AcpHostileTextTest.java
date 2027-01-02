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

import com.agentclientprotocol.sdk.spec.AcpSchema;
import com.agentclientprotocol.sdk.spec.AcpSchema.CreateElicitationRequest;
import com.agentclientprotocol.sdk.spec.AcpSchema.CreateElicitationResponse;
import com.agentclientprotocol.sdk.spec.AcpSchema.ElicitationPropertySchema;
import com.agentclientprotocol.sdk.spec.AcpSchema.ElicitationSchema;
import com.agentclientprotocol.sdk.spec.AcpSchema.EnumOption;
import com.agentclientprotocol.sdk.spec.AcpSchema.IntegerPropertySchema;
import com.agentclientprotocol.sdk.spec.AcpSchema.NumberPropertySchema;
import com.agentclientprotocol.sdk.spec.AcpSchema.StringPropertySchema;
import java.awt.Component;
import java.awt.Dialog;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.plaf.basic.BasicHTML;
import junit.framework.TestCase;
import org.netbeans.modules.acp.api.AcpSessionInfo;
import org.netbeans.modules.acp.mcp.spi.McpCallContext;
import org.netbeans.modules.acp.mcp.spi.McpToolProvider;
import org.netbeans.modules.acp.mcp.spi.McpToolRegistry;
import org.openide.DialogDescriptor;
import org.openide.DialogDisplayer;
import org.openide.NotifyDescriptor;
import org.openide.util.test.MockLookup;

/** Text from agents and tool providers is shown as text: HTML in it is not rendered. */
public class AcpHostileTextTest extends TestCase {

    private static final String HOSTILE = "<html><img src='http://example.invalid/x'>";

    public void testToolsPopupEscapesToolText() {
        MockLookup.setInstances(new HostileProvider());
        McpToolRegistry registry = McpToolRegistry.getInstance();
        registry.refresh();
        try {
            JPopupMenu popup = AcpTools.popup(registry, Set.of());
            List<String> labels = new ArrayList<>();
            for (Component item : popup.getComponents()) {
                if (item instanceof JMenuItem menuItem) {
                    labels.add(menuItem.getText());
                }
            }
            assertEquals(2, labels.size());
            for (String label : labels) {
                assertFalse(label, label.contains("<img"));
                assertFalse(label, label.contains("<html><img"));
            }
            assertTrue(labels.get(1), labels.get(1).contains("&lt;html&gt;&lt;img"));
            assertTrue(labels.get(1), labels.get(1).contains("&lt;b&gt;tool&lt;/b&gt;"));
        } finally {
            MockLookup.setInstances();
            registry.refresh();
        }
    }

    public void testToolSummaries() {
        assertNull(AcpTools.summary(null));
        assertEquals("Short.", AcpTools.summary("Short."));
        assertEquals("First sentence.", AcpTools.summary("First sentence. " + "x".repeat(100)));
        assertEquals("y".repeat(80) + "...", AcpTools.summary("y".repeat(100)));
    }

    public void testElicitationChoicesAreText() {
        MockLookup.setInstances(displayer(dialog -> {
            JPanel form = (JPanel) ((JScrollPane) dialog.getMessage()).getViewport().getView();
            for (Component component : form.getComponents()) {
                if (component instanceof JComboBox<?> choices) {
                    @SuppressWarnings("unchecked")
                    JList<Object> list = new JList<>();
                    Component shown = ((JComboBox<Object>) choices).getRenderer()
                            .getListCellRendererComponent(list, choices.getItemAt(1), 1, false, false);
                    JLabel label = (JLabel) shown;
                    assertEquals(HOSTILE, label.getText());
                    assertNull("no HTML view", label.getClientProperty(BasicHTML.propertyKey));
                    choices.setSelectedIndex(1);
                } else if (component instanceof JSpinner spinner) {
                    Object value = spinner.getValue();
                    if (value instanceof Long) {
                        assertEquals(Long.valueOf(10), value);
                        spinner.setValue(42L);
                    } else {
                        assertEquals(1.5, value);
                        spinner.setValue(2.5);
                    }
                }
            }
            return dialog.getOptions()[0];
        }));
        try {
            Map<String, ElicitationPropertySchema> fields = new LinkedHashMap<>();
            fields.put("mode", StringPropertySchema.singleSelect("Mode",
                    List.of(new EnumOption("safe", "Safe"), new EnumOption("evil", HOSTILE))));
            fields.put("count", new IntegerPropertySchema("integer", "Count", null, 5L, 10L, 100L));
            fields.put("ratio", new NumberPropertySchema("number", "Ratio", null, 1.5, 0.0, 2.0));
            CreateElicitationResponse response = AcpElicitationDialog.show(CreateElicitationRequest.form(
                    "session", "Input", new ElicitationSchema("object", fields, List.of(), "Input", null)));
            assertEquals(CreateElicitationResponse.accept(Map.of("mode", "evil", "count", 42L, "ratio", 2.0)),
                    response);
        } finally {
            MockLookup.setInstances();
        }
    }

    public void testSessionTitlesAreText() {
        AcpSessionInfo session = new AcpSessionInfo("id", HOSTILE, null);
        AcpSessionBrowser.SessionListCellRenderer renderer =
                new AcpSessionBrowser.SessionListCellRenderer(Map.of(session, Instant.now()));
        JLabel shown = (JLabel) renderer.getListCellRendererComponent(new JList<>(), session, 0, false, false);
        assertTrue(shown.getText(), shown.getText().contains(HOSTILE));
        assertNull("no HTML view", shown.getClientProperty(BasicHTML.propertyKey));
        assertFalse(shown.getToolTipText(), shown.getToolTipText().contains("<img"));
    }

    public static final class HostileProvider implements McpToolProvider {
        @Override
        public List<McpToolDefinition> getTools(McpCallContext context) {
            return List.of(new McpToolDefinition(HOSTILE, "<b>tool</b> & more", Map.of("type", "object")));
        }

        @Override
        public Map<String, Object> executeTool(String name, Map<String, Object> arguments, McpCallContext context) {
            throw new UnsupportedOperationException();
        }
    }

    private static DialogDisplayer displayer(java.util.function.Function<NotifyDescriptor, Object> choose) {
        return new DialogDisplayer() {
            @Override
            public Object notify(NotifyDescriptor descriptor) {
                return choose.apply(descriptor);
            }

            @Override
            public Dialog createDialog(DialogDescriptor descriptor) {
                throw new UnsupportedOperationException();
            }
        };
    }

    public void testTerminalConfirmationShowsWhatItSets() {
        AcpSchema.CreateTerminalRequest request = new AcpSchema.CreateTerminalRequest("s", "make",
                List.of("all", "x\nrm -rf /"), "/work", List.of(
                        new AcpSchema.EnvVariable("LD_PRELOAD", "/tmp/evil.so"),
                        new AcpSchema.EnvVariable("PATH", "/tmp/bin\nHOME=/home/user"),
                        new AcpSchema.EnvVariable("UNSET", null)), null);
        String details = AcpChatTopComponent.terminalDetails(request);
        List<String> lines = List.of(details.split("\n"));
        assertEquals(details, List.of("make", "all", "x\\nrm -rf /", "", "Working directory: /work",
                "Environment overrides:", "  LD_PRELOAD=/tmp/evil.so", "  PATH=/tmp/bin\\nHOME=/home/user"), lines);
        assertEquals("make", AcpChatTopComponent.terminalDetails(
                new AcpSchema.CreateTerminalRequest("s", "make", null, null, List.of(), null)));
        assertEquals("make \\u202E", AcpChatTopComponent.terminalDetails(
                new AcpSchema.CreateTerminalRequest("s", "make \u202E", null, null, null, null)));
    }
}
