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

import java.awt.Color;
import java.util.List;
import java.util.Map;
import javax.swing.JEditorPane;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.text.html.CSS;
import javax.swing.text.html.HTMLDocument;
import javax.swing.text.html.HTMLEditorKit;
import javax.swing.text.html.StyleSheet;
import junit.framework.TestCase;

public class ChatPaletteTest extends TestCase {

    /** Text and the background it is shown on. */
    private static final List<List<String>> PAIRS = List.of(
            List.of("text", "user-bg"), List.of("text", "agent-bg"), List.of("text", "system-bg"),
            List.of("text", "tool-bg"), List.of("text", "plan-bg"), List.of("text", "header-bg"),
            List.of("thought", "thought-bg"), List.of("code", "code-bg"));
    /** Accents, on the messages that carry them. */
    private static final List<List<String>> ACCENTS = List.of(
            List.of("user-label", "user-bg"), List.of("agent-label", "agent-bg"), List.of("link", "agent-bg"),
            List.of("tool-kind", "tool-bg"), List.of("added", "tool-bg"), List.of("removed", "tool-bg"),
            List.of("progress", "tool-bg"), List.of("location", "tool-bg"), List.of("added", "agent-bg"),
            List.of("removed", "agent-bg"), List.of("quote", "agent-bg"));

    public void testPalettesNameTheSameColors() {
        assertEquals(ChatPalette.LIGHT.keySet(), ChatPalette.DARK.keySet());
        assertEquals(ChatPalette.rules(ChatPalette.LIGHT).size(), ChatPalette.rules(ChatPalette.DARK).size());
        for (String rule : ChatPalette.rules(ChatPalette.DARK)) {
            assertFalse(rule, rule.contains("{text}") || rule.matches(".*\\{[a-z-]+\\}.*"));
        }
        try {
            ChatPalette.rules(Map.of("text", "#000000"));
            fail("A palette must give every color");
        } catch (IllegalArgumentException expected) {
        }
    }

    public void testTextIsReadable() {
        for (Map<String, String> palette : List.of(ChatPalette.LIGHT, ChatPalette.DARK)) {
            assertContrast(palette, PAIRS);
        }
        assertContrast(ChatPalette.DARK, ACCENTS);
    }

    public void testDarkLookAndFeelGetsTheDarkPalette() {
        Object marker = UIManager.get("nb.dark.theme");
        Object background = UIManager.get("EditorPane.background");
        try {
            UIManager.put("nb.dark.theme", null);
            UIManager.put("EditorPane.background", Color.WHITE);
            assertSame(ChatPalette.LIGHT, ChatPalette.current());
            UIManager.put("EditorPane.background", new Color(0x2B2B2B));
            assertSame(ChatPalette.DARK, ChatPalette.current());
            UIManager.put("EditorPane.background", Color.WHITE);
            UIManager.put("nb.dark.theme", Boolean.TRUE);
            assertSame(ChatPalette.DARK, ChatPalette.current());
        } finally {
            UIManager.put("nb.dark.theme", marker);
            UIManager.put("EditorPane.background", background);
        }
    }

    public void testChatStylesStayInTheChat() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            ChatRenderer renderer = new ChatRenderer();
            JEditorPane pane = (JEditorPane) renderer.getViewport().getView();
            StyleSheet chat = ((HTMLDocument) pane.getDocument()).getStyleSheet();
            Object expected = ChatPalette.current().get("user-bg");
            assertEquals(expected.toString().toLowerCase(),
                    String.valueOf(chat.getRule(".user-msg").getAttribute(CSS.Attribute.BACKGROUND_COLOR)).toLowerCase());
            StyleSheet shared = new HTMLEditorKit().getStyleSheet();
            assertNull("the IDE's other HTML views keep their style",
                    shared.getRule(".user-msg").getAttribute(CSS.Attribute.BACKGROUND_COLOR));
            assertNull(shared.getRule("pre").getAttribute(CSS.Attribute.BACKGROUND_COLOR));
        });
    }

    private static void assertContrast(Map<String, String> palette, List<List<String>> pairs) {
        for (List<String> pair : pairs) {
            double ratio = contrast(Color.decode(palette.get(pair.get(0))), Color.decode(palette.get(pair.get(1))));
            assertTrue(pair + " contrast " + ratio, ratio >= 4.5);
        }
    }

    private static double contrast(Color a, Color b) {
        double la = ChatPalette.luminance(a);
        double lb = ChatPalette.luminance(b);
        return (Math.max(la, lb) + 0.05) / (Math.min(la, lb) + 0.05);
    }
}
