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
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.swing.UIManager;
import javax.swing.text.html.HTMLEditorKit;
import javax.swing.text.html.StyleSheet;

import static java.util.Map.entry;

/**
 * The style of the chat, in light colors or, under a dark look and feel, in
 * dark ones. The rules name their colors, {@code {user-bg}} for instance, and
 * each palette gives every name a value.
 */
final class ChatPalette {

    private static final List<String> RULES = List.of(
            "body { font-family: sans-serif; font-size: 12px; margin: 8px; color: {text}; }",
            "a { color: {link}; }",
            ".user-msg { background-color: {user-bg}; padding: 8px; margin: 6px 40px 6px 0; border-left: 4px solid {user-border}; }",
            ".agent-msg { background-color: {agent-bg}; padding: 8px; margin: 6px 0 6px 40px; border-left: 4px solid {agent-border}; }",
            ".system-msg { background-color: {system-bg}; padding: 6px; margin: 4px 0; border-left: 4px solid {system-border}; }",
            ".thought { color: {thought}; font-style: italic; padding: 4px 8px; margin: 2px 0 2px 40px; background-color: {thought-bg}; }",
            ".tool-call { background-color: {tool-bg}; padding: 6px; margin: 4px 0 4px 40px; border-left: 4px solid {tool-border}; }",
            ".plan { background-color: {plan-bg}; padding: 6px; margin: 4px 0 4px 40px; border-left: 4px solid {plan-border}; }",
            ".user-label { color: {user-label}; font-weight: bold; }",
            ".agent-label { color: {agent-label}; font-weight: bold; }",
            ".diff-add { color: {added}; }",
            ".diff-del { color: {removed}; }",
            ".diff-link { color: {link}; }",
            ".tc-kind { color: {tool-kind}; font-weight: bold; }",
            ".tc-status-completed { color: {added}; }",
            ".tc-status-failed { color: {removed}; }",
            ".tc-status-progress { color: {progress}; }",
            ".tc-location { color: {location}; font-size: 11px; }",
            "pre { background-color: {code-bg}; color: {code}; padding: 8px; overflow-x: auto; }",
            "code { font-family: monospace; }",
            "h1 { font-size: 16px; margin: 8px 0 4px; }",
            "h2 { font-size: 14px; margin: 6px 0 4px; }",
            "h3 { font-size: 13px; margin: 4px 0 2px; }",
            "table { border-collapse: collapse; margin: 4px 0; }",
            "th, td { border: 1px solid {rule}; padding: 4px 8px; }",
            "th { background-color: {header-bg}; font-weight: bold; }",
            "blockquote { border-left: 3px solid {rule}; padding-left: 8px; color: {quote}; margin: 4px 0; }",
            "ul, ol { margin: 4px 0 4px 20px; }");

    static final Map<String, String> LIGHT = Map.ofEntries(
            entry("text", "#212121"),
            entry("link", "#1565C0"),
            entry("user-bg", "#BBDEFB"),
            entry("user-border", "#1976D2"),
            entry("agent-bg", "#E8E8E8"),
            entry("agent-border", "#616161"),
            entry("system-bg", "#FFF9C4"),
            entry("system-border", "#F9A825"),
            entry("thought", "#666666"),
            entry("thought-bg", "#F5F5F5"),
            entry("tool-bg", "#FFF3E0"),
            entry("tool-border", "#FF9800"),
            entry("plan-bg", "#E8F5E9"),
            entry("plan-border", "#4CAF50"),
            entry("user-label", "#1565C0"),
            entry("agent-label", "#424242"),
            entry("added", "#2E7D32"),
            entry("removed", "#C62828"),
            entry("tool-kind", "#E65100"),
            entry("progress", "#F57F17"),
            entry("location", "#5C6BC0"),
            entry("code-bg", "#263238"),
            entry("code", "#EEFFFF"),
            entry("rule", "#CCCCCC"),
            entry("header-bg", "#F0F0F0"),
            entry("quote", "#666666"));

    static final Map<String, String> DARK = Map.ofEntries(
            entry("text", "#E0E0E0"),
            entry("link", "#90CAF9"),
            entry("user-bg", "#1E3A5F"),
            entry("user-border", "#64B5F6"),
            entry("agent-bg", "#2E2E2E"),
            entry("agent-border", "#9E9E9E"),
            entry("system-bg", "#3D3514"),
            entry("system-border", "#FBC02D"),
            entry("thought", "#B0B0B0"),
            entry("thought-bg", "#262626"),
            entry("tool-bg", "#3A2A12"),
            entry("tool-border", "#FFA726"),
            entry("plan-bg", "#1B3320"),
            entry("plan-border", "#66BB6A"),
            entry("user-label", "#90CAF9"),
            entry("agent-label", "#EEEEEE"),
            entry("added", "#81C784"),
            entry("removed", "#EF9A9A"),
            entry("tool-kind", "#FFB74D"),
            entry("progress", "#FFD54F"),
            entry("location", "#9FA8DA"),
            entry("code-bg", "#1A2327"),
            entry("code", "#EEFFFF"),
            entry("rule", "#555555"),
            entry("header-bg", "#333333"),
            entry("quote", "#B0B0B0"));

    private static final Pattern NAME = Pattern.compile("\\{([a-z-]+)\\}"); // NOI18N

    private ChatPalette() {
    }

    /**
     * A style sheet of the chat's own: the default one of {@link HTMLEditorKit}
     * is shared by every HTML view of the IDE, so rules added to it would style
     * them all.
     */
    static StyleSheet styleSheet(Map<String, String> palette) {
        StyleSheet sheet = new StyleSheet();
        sheet.addStyleSheet(new HTMLEditorKit().getStyleSheet());
        for (String rule : rules(palette)) {
            sheet.addRule(rule);
        }
        return sheet;
    }

    static List<String> rules(Map<String, String> palette) {
        List<String> rules = new ArrayList<>(RULES.size());
        for (String rule : RULES) {
            Matcher name = NAME.matcher(rule);
            StringBuilder resolved = new StringBuilder();
            while (name.find()) {
                String color = palette.get(name.group(1));
                if (color == null) {
                    throw new IllegalArgumentException("No color for " + name.group()); // NOI18N
                }
                name.appendReplacement(resolved, color);
            }
            name.appendTail(resolved);
            rules.add(resolved.toString());
        }
        return rules;
    }

    /** The dark colors under a dark look and feel, else the light ones. */
    static Map<String, String> current() {
        return isDark() ? DARK : LIGHT;
    }

    /**
     * NetBeans marks its dark looks and feels; for others, the editor background
     * tells: below this luminance, the light text of the dark palette reads
     * better on it than the dark text of the light one.
     */
    private static final double DARK_BELOW = 0.18;

    /** Whether the look and feel is dark. */
    static boolean isDark() {
        if (UIManager.getBoolean("nb.dark.theme")) { // NOI18N
            return true;
        }
        Color background = UIManager.getColor("EditorPane.background"); // NOI18N
        return background != null && luminance(background) < DARK_BELOW;
    }

    /** Relative luminance, as WCAG defines it: 0 for black, 1 for white. */
    static double luminance(Color color) {
        return 0.2126 * linear(color.getRed()) + 0.7152 * linear(color.getGreen()) + 0.0722 * linear(color.getBlue());
    }

    private static double linear(int channel) {
        double c = channel / 255.0;
        return c <= 0.03928 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4);
    }
}
