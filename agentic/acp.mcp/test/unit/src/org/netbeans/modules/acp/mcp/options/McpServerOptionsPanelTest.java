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

import java.net.InetAddress;
import java.net.ServerSocket;
import java.util.ArrayList;
import java.util.List;
import org.netbeans.junit.NbTestCase;
import org.netbeans.modules.acp.mcp.McpHttpEndpoint;
import org.netbeans.modules.acp.mcp.McpServerManager;
import org.netbeans.spi.options.OptionsPanelController;
import org.openide.util.Lookup;
import org.openide.util.NbPreferences;

public class McpServerOptionsPanelTest extends NbTestCase {

    private McpServerOptionsPanelController controller;
    private McpServerOptionsPanel panel;
    private final List<String> events = new ArrayList<>();

    public McpServerOptionsPanelTest(String name) {
        super(name);
    }

    @Override
    protected boolean runInEQ() {
        return true;
    }

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        NbPreferences.forModule(McpHttpEndpoint.class).clear();
        controller = new McpServerOptionsPanelController();
        panel = (McpServerOptionsPanel) controller.getComponent(Lookup.EMPTY);
        controller.addPropertyChangeListener(e -> events.add(e.getPropertyName()));
        controller.update();
    }

    public void testShowsTheDefaults() {
        assertEquals("127.0.0.1", panel.host.getText());
        assertFalse(panel.fixedPort.isSelected());
        assertFalse(panel.port.isEnabled());
        assertEquals("/mcp", panel.path.getText());
        assertEquals(Bundle.MSG_EndpointAnyPort("127.0.0.1", "/mcp"), panel.endpoint.getText());
        assertEquals(Bundle.MSG_NotRunning(), panel.running.getText());
        assertFalse(panel.retry.isVisible());
        assertTrue(controller.isValid());
        assertFalse(controller.isChanged());
        assertTrue("Loading fires no change", events.isEmpty());
    }

    public void testTypedPortIsStoredWithoutFocusLoss() {
        panel.fixedPort.doClick();
        assertTrue(panel.port.isEnabled());
        panel.portField().setText("8123");
        assertTrue(events.contains(OptionsPanelController.PROP_CHANGED));
        assertTrue(controller.isValid());
        assertTrue(controller.isChanged());
        assertEquals("http://127.0.0.1:8123/mcp", panel.endpoint.getText());
        controller.applyChanges();
        assertEquals(new McpHttpEndpoint("127.0.0.1", 8123, "/mcp"), McpHttpEndpoint.load());
        assertFalse(controller.isChanged());
    }

    public void testInvalidValuesBlockApply() {
        panel.fixedPort.doClick();
        for (String port : new String[] {"70000", "0", "abc", ""}) {
            panel.portField().setText(port);
            assertFalse(port, controller.isValid());
            assertEquals(port, Bundle.MSG_InvalidPort(), panel.error.getText());
        }
        panel.portField().setText("8123");
        panel.host.setText("not a host");
        assertFalse(controller.isValid());
        assertEquals(Bundle.MSG_InvalidHost(), panel.error.getText());
        panel.host.setText("127.0.0.1");
        panel.path.setText("/bad path");
        assertFalse(controller.isValid());
        assertEquals(Bundle.MSG_InvalidPath(), panel.error.getText());

        controller.applyChanges();
        assertEquals("Nothing invalid is stored", McpHttpEndpoint.DEFAULT, McpHttpEndpoint.load());
    }

    public void testWarnsOnlyForHostsBeyondLoopback() {
        panel.host.setText("127.0.0.2");
        assertEquals(" ", panel.error.getText());
        panel.host.setText("192.168.1.5");
        assertTrue(controller.isValid());
        assertEquals(Bundle.MSG_RemoteHost(), panel.error.getText());
        assertEquals("http://192.168.1.5:<any free port>/mcp", panel.endpoint.getText());
    }

    public void testWildcardHostIsRefused() {
        for (String host : new String[] {"0.0.0.0", "::", "[::]"}) {
            panel.host.setText(host);
            assertFalse(host, controller.isValid());
            assertEquals(host, Bundle.MSG_WildcardHost(), panel.error.getText());
        }
        for (String host : new String[] {"0", "localhost", "my-box.local"}) {
            panel.host.setText(host);
            assertFalse(host, controller.isValid());
            assertEquals(host, Bundle.MSG_InvalidHost(), panel.error.getText());
        }
        controller.applyChanges();
        assertEquals(McpHttpEndpoint.DEFAULT, McpHttpEndpoint.load());
    }

    /** The move to a port in use fails, and the server goes back: OK with the same values tries again. */
    public void testFailedMoveIsRetriedFromOptions() throws Exception {
        McpServerManager manager = McpServerManager.getInstance();
        try {
            String former = manager.ensureHttpRunning();
            assertNotNull(former);
            int busyPort;
            try (ServerSocket busy = new ServerSocket(0, 0, InetAddress.getByName("127.0.0.1"))) {
                busyPort = busy.getLocalPort();
                controller.update();
                panel.fixedPort.doClick();
                panel.portField().setText(Integer.toString(busyPort));
                controller.applyChanges();
                waitForApply();
                assertEquals("Went back to the former URL", former, manager.getHttpUrl());
            }
            controller.update();
            assertEquals(Integer.toString(busyPort), panel.portField().getText());
            assertEquals(Bundle.MSG_RunningElsewhere(former), panel.running.getText());
            assertTrue(panel.retry.isVisible());
            assertFalse("Nothing to apply: the endpoint is saved", controller.isChanged());

            // The port is free now, but OK without an edit, as for another panel, moves nothing.
            controller.applyChanges();
            waitForApply();
            assertEquals("OK does not retry", former, manager.getHttpUrl());

            panel.retry.doClick();
            assertFalse("Disabled while the move runs", panel.retry.isEnabled());
            waitForApply();
            assertEquals("http://127.0.0.1:" + busyPort + "/mcp", manager.getHttpUrl());
            panel.refreshRunning();
            assertEquals(manager.getHttpUrl(), panel.running.getText());
            assertFalse(panel.retry.isVisible());
            assertFalse(controller.isChanged());
        } finally {
            manager.stop();
        }
    }

    /** After a failed move, Restore Defaults keeps the server where it went back, without restarting it. */
    public void testRestoringTheFormerEndpointAfterAFailedMove() throws Exception {
        McpServerManager manager = McpServerManager.getInstance();
        try {
            String former = manager.ensureHttpRunning();
            try (ServerSocket busy = new ServerSocket(0, 0, InetAddress.getByName("127.0.0.1"))) {
                controller.update();
                panel.fixedPort.doClick();
                panel.portField().setText(Integer.toString(busy.getLocalPort()));
                controller.applyChanges();
                waitForApply();
            }
            controller.update();
            assertEquals(Bundle.MSG_RunningElsewhere(former), panel.running.getText());
            assertTrue(panel.retry.isVisible());

            panel.defaults.doClick();
            assertTrue("The defaults differ from the stored endpoint", controller.isChanged());
            controller.applyChanges();
            waitForApply();
            assertEquals("Not restarted on another port", former, manager.getHttpUrl());
            controller.update();
            assertEquals("No move pending", former, panel.running.getText());
            assertFalse(panel.retry.isVisible());
            assertFalse(controller.isChanged());
        } finally {
            manager.stop();
        }
    }

    /** The controller's processor runs one task at a time: an empty one ends after the apply. */
    private static void waitForApply() {
        McpServerOptionsPanelController.RP.post(() -> { }).waitFinished();
    }

    public void testRestoreDefaults() {
        new McpHttpEndpoint("127.0.0.2", 8765, "/ide").store();
        controller.update();
        assertEquals("127.0.0.2", panel.host.getText());
        assertTrue(panel.fixedPort.isSelected());
        assertEquals("8765", panel.portField().getText());
        assertFalse(controller.isChanged());

        panel.defaults.doClick();
        assertTrue(controller.isChanged());
        assertEquals("127.0.0.1", panel.host.getText());
        assertFalse(panel.fixedPort.isSelected());
        assertEquals("/mcp", panel.path.getText());
        controller.applyChanges();
        assertEquals(McpHttpEndpoint.DEFAULT, McpHttpEndpoint.load());
    }

    public void testCancelReloadsTheStoredEndpoint() {
        panel.path.setText("/other");
        assertTrue(controller.isChanged());
        controller.cancel();
        controller.update();
        assertEquals("/mcp", panel.path.getText());
        assertFalse(controller.isChanged());
    }
}
