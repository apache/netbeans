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

import java.net.URI;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import javax.swing.JEditorPane;
import javax.swing.event.HyperlinkEvent;
import junit.framework.TestCase;
import org.openide.awt.HtmlBrowser;
import org.openide.util.test.MockLookup;

public class AcpAgentConfigPanelTest extends TestCase {

    public void testTransportInfoNamesWhatASandboxMustExposeAndOpensLinks() throws Exception {
        List<URL> shown = new ArrayList<>();
        MockLookup.setInstances(new HtmlBrowser.URLDisplayer() {
            @Override
            public void showURL(URL url) {
                shown.add(url);
            }
        });
        try {
            JEditorPane info = AcpAgentConfigPanel.createTransportInfo();
            String text = info.getDocument().getText(0, info.getDocument().getLength());
            assertTrue(text, text.contains(System.getProperty("java.home")));
            assertTrue(text, text.contains(".netbeans-mcp/ide"));
            assertFalse(info.isEditable());

            int width = info.getPreferredSize().width;
            assertEquals("wrapped at a fixed width", info.getFontMetrics(info.getFont()).charWidth('n') * 60, width);
            assertTrue("several lines tall", info.getPreferredSize().height > 3 * info.getFontMetrics(info.getFont()).getHeight());

            URL link = URI.create("https://agentclientprotocol.com/").toURL();
            info.fireHyperlinkUpdate(new HyperlinkEvent(info, HyperlinkEvent.EventType.ENTERED, link));
            assertEquals(List.of(), shown);
            info.fireHyperlinkUpdate(new HyperlinkEvent(info, HyperlinkEvent.EventType.ACTIVATED, link));
            assertEquals(List.of(link), shown);
        } finally {
            MockLookup.setInstances();
        }
    }
}
