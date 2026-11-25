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
import java.awt.Component;
import java.awt.Container;
import java.awt.Dialog;
import java.util.List;
import javax.swing.JRadioButton;
import javax.swing.SwingUtilities;
import junit.framework.TestCase;
import org.openide.DialogDescriptor;
import org.openide.DialogDisplayer;
import org.openide.NotifyDescriptor;
import org.openide.util.test.MockLookup;

public class AcpPermissionDialogTest extends TestCase {

    public void testSelectedOptionIsReturned() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            MockLookup.setInstances(new DialogDisplayer() {
                @Override
                public Object notify(NotifyDescriptor descriptor) {
                    Component panel = (Component) descriptor.getMessage();
                    // Remembering a choice is the agent's "allow always" option, not a client checkbox.
                    assertNull(findComponent(panel, javax.swing.JCheckBox.class));
                    assertNotNull(findComponent(panel, JRadioButton.class, "Allow always"));
                    findComponent(panel, JRadioButton.class, "Reject once").setSelected(true);
                    return NotifyDescriptor.OK_OPTION;
                }

                @Override
                public Dialog createDialog(DialogDescriptor descriptor) {
                    throw new UnsupportedOperationException();
                }
            });
            try {
                var tool = new AcpSchema.ToolCallUpdate("call", "Edit file", "edit_file",
                        AcpSchema.ToolKind.EDIT, null, null, null, null, null, null);
                var request = new AcpSchema.RequestPermissionRequest("session", tool, List.of(
                        new AcpSchema.PermissionOption("allow", "Allow once", AcpSchema.PermissionOptionKind.ALLOW_ONCE),
                        new AcpSchema.PermissionOption("always", "Allow always", AcpSchema.PermissionOptionKind.ALLOW_ALWAYS),
                        new AcpSchema.PermissionOption("reject", "Reject once", AcpSchema.PermissionOptionKind.REJECT_ONCE)));
                var response = AcpPermissionDialog.showPermissionRequest(request);
                assertEquals(new AcpSchema.PermissionSelected("reject"), response.outcome());
            } finally {
                MockLookup.setInstances();
            }
        });
    }

    public void testAnEmptyInputIsNotShown() throws Exception {
        assertNull(shownInput(java.util.Map.of()));
        assertNull(shownInput("{ }"));
        assertNull(shownInput(null));
        assertEquals("{command=ls -la}", shownInput(java.util.Map.of("command", "ls -la")));
    }

    private static final AcpSchema.ToolCallUpdate EDIT = new AcpSchema.ToolCallUpdate("call", "Edit file",
            "edit_file", AcpSchema.ToolKind.EDIT, null, null, null, null, null, null);

    /** The user picks an option: OK is disabled until then. */
    public void testNothingIsPreselected() throws Exception {
        AcpSchema.RequestPermissionResponse response = show(request(EDIT), descriptor -> {
            Component panel = (Component) descriptor.getMessage();
            for (JRadioButton button : findAll(panel, JRadioButton.class)) {
                assertFalse(button.getText(), button.isSelected());
            }
            assertFalse(descriptor.isValid());
            findComponent(panel, JRadioButton.class, "Reject once").setSelected(true);
            assertTrue(descriptor.isValid());
            return NotifyDescriptor.OK_OPTION;
        });
        assertEquals(new AcpSchema.PermissionSelected("reject"), response.outcome());
    }

    public void testEscapeAndCloseCancel() throws Exception {
        for (Object closed : List.of(NotifyDescriptor.CANCEL_OPTION, NotifyDescriptor.CLOSED_OPTION)) {
            AcpSchema.RequestPermissionResponse response = show(request(EDIT), descriptor -> {
                findComponent((Component) descriptor.getMessage(), JRadioButton.class, "Allow always").setSelected(true);
                return closed;
            });
            assertTrue(response.outcome() instanceof AcpSchema.PermissionCancelled);
        }
        AcpSchema.RequestPermissionResponse none = show(request(EDIT), descriptor -> NotifyDescriptor.OK_OPTION);
        assertTrue("OK without a choice", none.outcome() instanceof AcpSchema.PermissionCancelled);
    }

    /** An agent cannot make a label HTML, nor pass an "allow always" off as "allow once". */
    public void testAgentTextIsPlainAndKindsAreShown() throws Exception {
        String html = "<html><img src='http://example.invalid/x.png'>Allow once";
        var tool = new AcpSchema.ToolCallUpdate("call", "<html><b>Safe</b>", "<html>tool",
                AcpSchema.ToolKind.EDIT, null, null, null, null, null, null);
        var request = new AcpSchema.RequestPermissionRequest("session", tool, List.of(
                new AcpSchema.PermissionOption("always", html, AcpSchema.PermissionOptionKind.ALLOW_ALWAYS)));
        show(request, descriptor -> {
            Component panel = (Component) descriptor.getMessage();
            JRadioButton option = findComponent(panel, JRadioButton.class, html);
            assertNull(option.getClientProperty(javax.swing.plaf.basic.BasicHTML.propertyKey));
            List<String> plainLabels = new java.util.ArrayList<>();
            for (javax.swing.JLabel label : findAll(panel, javax.swing.JLabel.class)) {
                if (label.getText() != null && label.getText().startsWith("<html>")) {
                    assertNull(label.getText(), label.getClientProperty(javax.swing.plaf.basic.BasicHTML.propertyKey));
                    plainLabels.add(label.getText());
                }
            }
            assertEquals(List.of("<html>tool", "<html><b>Safe</b>"), plainLabels);
            assertNotNull(findLabel(panel, "allows this call and the next ones"));
            return NotifyDescriptor.CANCEL_OPTION;
        });
    }

    public void testDetailsShowWhatTheCallDoes() {
        var tool = new AcpSchema.ToolCallUpdate("call", "Edit", null, AcpSchema.ToolKind.EDIT, null,
                List.of(new AcpSchema.ToolCallDiff("diff", "/w/A.java", "old", "new text"),
                        new AcpSchema.ToolCallTerminal("terminal", "t1"),
                        new AcpSchema.ToolCallContentBlock("content", new AcpSchema.TextContent("Explanation"))),
                List.of(new AcpSchema.ToolCallLocation("/w/A.java", 12), new AcpSchema.ToolCallLocation("/w/B.java", null)),
                java.util.Map.of("path", "/w/A.java"), null, null);
        assertEquals("Files:\n  /w/A.java:12\n  /w/B.java\n\n"
                + "Changes:\n/w/A.java\nnew text\n\nRuns in terminal t1\n\nExplanation\n\n"
                + "Input:\n{path=/w/A.java}", AcpPermissionDialog.details(tool));
        String longText = "x".repeat(5000);
        var big = new AcpSchema.ToolCallUpdate("call", "Run", null, AcpSchema.ToolKind.EXECUTE, null,
                null, null, longText, null, null);
        assertEquals("x".repeat(4000) + "\u2026 (1000 more characters)", AcpPermissionDialog.details(big));
        assertNull(AcpPermissionDialog.details(null));
    }

    /** An agent that goes away while the dialog is open does not hold its thread. */
    public void testEndedConnectionReleasesTheAgent() throws Exception {
        long poll = AcpDialogs.pollMillis;
        AcpDialogs.pollMillis = 20;
        java.util.concurrent.CountDownLatch shown = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.atomic.AtomicReference<java.awt.SecondaryLoop> loop =
                new java.util.concurrent.atomic.AtomicReference<>();
        MockLookup.setInstances(displayer(descriptor -> {
            // A modal dialog: events go on while it is open.
            loop.set(java.awt.Toolkit.getDefaultToolkit().getSystemEventQueue().createSecondaryLoop());
            shown.countDown();
            loop.get().enter();
            findComponent((Component) descriptor.getMessage(), JRadioButton.class, "Allow once").setSelected(true);
            return NotifyDescriptor.OK_OPTION;
        }));
        try {
            long start = System.nanoTime();
            AcpSchema.RequestPermissionResponse response = AcpPermissionDialog.showPermissionRequest(
                    request(EDIT), () -> shown.getCount() == 0);
            assertTrue(response.outcome() instanceof AcpSchema.PermissionCancelled);
            assertTrue(System.nanoTime() - start < java.util.concurrent.TimeUnit.SECONDS.toNanos(10));
        } finally {
            if (loop.get() != null) {
                loop.get().exit();
            }
            SwingUtilities.invokeAndWait(() -> { });
            MockLookup.setInstances();
            AcpDialogs.pollMillis = poll;
        }
    }

    private static AcpSchema.RequestPermissionRequest request(AcpSchema.ToolCallUpdate tool) {
        return new AcpSchema.RequestPermissionRequest("session", tool, List.of(
                new AcpSchema.PermissionOption("allow", "Allow once", AcpSchema.PermissionOptionKind.ALLOW_ONCE),
                new AcpSchema.PermissionOption("always", "Allow always", AcpSchema.PermissionOptionKind.ALLOW_ALWAYS),
                new AcpSchema.PermissionOption("reject", "Reject once", AcpSchema.PermissionOptionKind.REJECT_ONCE)));
    }

    /** Shows the dialog from an agent thread; the choice is made on the event thread. */
    private static AcpSchema.RequestPermissionResponse show(AcpSchema.RequestPermissionRequest request,
            java.util.function.Function<DialogDescriptor, Object> choose) {
        MockLookup.setInstances(displayer(choose));
        try {
            return AcpPermissionDialog.showPermissionRequest(request, () -> false);
        } finally {
            MockLookup.setInstances();
        }
    }

    private static DialogDisplayer displayer(java.util.function.Function<DialogDescriptor, Object> choose) {
        return new DialogDisplayer() {
            @Override
            public Object notify(NotifyDescriptor descriptor) {
                assertTrue(SwingUtilities.isEventDispatchThread());
                return choose.apply((DialogDescriptor) descriptor);
            }

            @Override
            public Dialog createDialog(DialogDescriptor descriptor) {
                throw new UnsupportedOperationException();
            }
        };
    }

    private static javax.swing.JLabel findLabel(Component panel, String text) {
        return findAll(panel, javax.swing.JLabel.class).stream().filter(l -> text.equals(l.getText()))
                .findFirst().orElse(null);
    }

    private static <T extends Component> List<T> findAll(Component component, Class<T> type) {
        List<T> found = new java.util.ArrayList<>();
        if (type.isInstance(component)) {
            found.add(type.cast(component));
        }
        if (component instanceof Container container) {
            for (Component child : container.getComponents()) {
                found.addAll(findAll(child, type));
            }
        }
        return found;
    }

    /** @return the text of the dialog's details, or {@code null} if it shows none */
    private static String shownInput(Object rawInput) throws Exception {
        java.util.concurrent.atomic.AtomicReference<String> shown = new java.util.concurrent.atomic.AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            MockLookup.setInstances(new DialogDisplayer() {
                @Override
                public Object notify(NotifyDescriptor descriptor) {
                    javax.swing.JTextArea details = findComponent((Component) descriptor.getMessage(),
                            javax.swing.JTextArea.class);
                    shown.set(details == null ? null : details.getText());
                    return NotifyDescriptor.CANCEL_OPTION;
                }

                @Override
                public Dialog createDialog(DialogDescriptor descriptor) {
                    throw new UnsupportedOperationException();
                }
            });
            try {
                var tool = new AcpSchema.ToolCallUpdate("call", "Run", null,
                        AcpSchema.ToolKind.EXECUTE, null, null, null, rawInput, null, null);
                AcpPermissionDialog.showPermissionRequest(new AcpSchema.RequestPermissionRequest("session", tool,
                        List.of(new AcpSchema.PermissionOption("allow", "Allow once",
                                AcpSchema.PermissionOptionKind.ALLOW_ONCE))));
            } finally {
                MockLookup.setInstances();
            }
        });
        return shown.get();
    }

    private static <T extends Component> T findComponent(Component component, Class<T> type) {
        return findComponent(component, type, null);
    }

    private static <T extends Component> T findComponent(Component component, Class<T> type,
            String radioLabel) {
        if (type.isInstance(component)
                && (radioLabel == null || radioLabel.equals(((JRadioButton) component).getText()))) {
            return type.cast(component);
        }
        if (component instanceof Container container) {
            for (Component child : container.getComponents()) {
                T found = findComponent(child, type, radioLabel);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }
}
