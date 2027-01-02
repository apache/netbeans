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

import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import org.netbeans.modules.acp.mcp.spi.McpToolProvider;
import org.netbeans.modules.acp.mcp.spi.McpToolRegistry;
import org.netbeans.modules.acp.ui.HtmlUtils;

/**
 * The IDE's MCP tools as an agent sees them: which are enabled for it, and
 * the popup that lists them. Their names and descriptions come from tool
 * providers, so they are shown as text, never as HTML.
 */
final class AcpTools {

    private static final int SUMMARY_CHARS = 80;

    private AcpTools() {
    }

    /**
     * Whether an agent has a tool.
     *
     * @param enabledTools the agent's tools, or {@code null} for those enabled by default
     */
    static boolean isEnabled(McpToolRegistry registry, Set<String> enabledTools, String tool) {
        return enabledTools != null ? enabledTools.contains(tool) : registry.isToolEnabledByDefault(tool);
    }

    /** The first sentence of a description, or its beginning if that is too long. */
    static String summary(String description) {
        if (description == null || description.length() <= SUMMARY_CHARS) {
            return description;
        }
        int dot = description.indexOf(". ");
        return dot > 0 && dot <= SUMMARY_CHARS ? description.substring(0, dot + 1)
                : description.substring(0, SUMMARY_CHARS) + "...";
    }

    /**
     * The popup listing the tools by provider, an agent's in bold and the
     * others in gray.
     *
     * @return the popup, or {@code null} if there is no tool
     */
    static JPopupMenu popup(McpToolRegistry registry, Set<String> enabledTools) {
        Map<String, List<McpToolProvider.McpToolDefinition>> toolsByProvider = registry.getToolsByProvider();
        if (toolsByProvider.isEmpty()) {
            return null;
        }
        JPopupMenu popup = new JPopupMenu();
        for (Map.Entry<String, List<McpToolProvider.McpToolDefinition>> group : toolsByProvider.entrySet()) {
            if (popup.getComponentCount() > 0) {
                popup.addSeparator();
            }
            popup.add(item("<html><b>" + HtmlUtils.escapeHtml(group.getKey()) + "</b></html>")); // NOI18N
            for (McpToolProvider.McpToolDefinition tool : group.getValue()) {
                popup.add(item(label(tool, isEnabled(registry, enabledTools, tool.name()))));
            }
        }
        return popup;
    }

    /** The HTML label of a tool, with its name and description escaped. */
    static String label(McpToolProvider.McpToolDefinition tool, boolean enabled) {
        String summary = summary(tool.description());
        String text = HtmlUtils.escapeHtml(tool.name())
                + (summary != null ? " &ndash; " + HtmlUtils.escapeHtml(summary) : ""); // NOI18N
        return enabled
                ? "<html>&nbsp;&nbsp;<b>" + text + "</b></html>" // NOI18N
                : "<html>&nbsp;&nbsp;<span style='color:gray'>" + text + "</span></html>"; // NOI18N
    }

    private static JMenuItem item(String html) {
        JMenuItem item = new JMenuItem(html);
        item.setEnabled(false);
        return item;
    }
}
