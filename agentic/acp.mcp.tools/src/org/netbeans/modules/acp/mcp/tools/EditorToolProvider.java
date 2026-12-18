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
package org.netbeans.modules.acp.mcp.tools;

import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;
import javax.swing.SwingUtilities;
import javax.swing.text.Document;
import javax.swing.text.JTextComponent;
import org.netbeans.api.editor.EditorRegistry;
import org.netbeans.modules.acp.mcp.spi.McpCallContext;
import org.netbeans.modules.acp.mcp.spi.McpToolProvider;
import org.netbeans.modules.acp.mcp.spi.ProjectPathGuard;
import org.netbeans.modules.acp.mcp.spi.ToolResult;
import org.openide.cookies.EditorCookie;
import org.openide.cookies.LineCookie;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;
import org.openide.loaders.DataObject;
import org.openide.text.Line;
import org.openide.util.lookup.ServiceProvider;
import org.openide.windows.TopComponent;

@ServiceProvider(service = McpToolProvider.class)
public final class EditorToolProvider implements McpToolProvider {

    private static final Logger LOG = Logger.getLogger(EditorToolProvider.class.getName());

    @Override
    public List<McpToolDefinition> getTools(McpCallContext context) {
        List<McpToolDefinition> tools = new ArrayList<>();

        tools.add(new McpToolDefinition(
                "get_current_file_context",
                "Returns the current file path, cursor offset, 1-based line and UTF-16 column, "
                + "and any text selection from the active editor tab. "
                + "Call when you see phrases like 'this file', 'highlighted text', 'selected text', 'selected code', "
                + "'current file', 'current line' or similar phrases indicating current editing context.",
                Map.of("type", "object", "properties", Map.of())
        ));

        tools.add(new McpToolDefinition(
                "get_tabs",
                "Returns a list of file paths currently open in editor tabs.",
                Map.of("type", "object", "properties", Map.of())
        ));

        tools.add(new McpToolDefinition(
                "open_pos",
                "Opens a file at the specified line number in the editor. Only works for files within open projects. "
                + "focus=false (default) opens the tab without stealing focus; "
                + "focus=true activates the editor — use only when the user explicitly asks to be taken to a location.",
                Map.of(
                        "type", "object",
                        "properties", Map.of(
                                "filePath", Map.of("type", "string", "description", "Absolute path to the file to open"),
                                "line", Map.of("type", "integer", "description", "Line number (1-indexed)"),
                                "focus", Map.of("type", "boolean", "description", "Whether to focus the editor window", "default", false)
                        ),
                        "required", List.of("filePath", "line")
                )
        ));

        return tools;
    }

    @Override
    public Map<String, Object> executeTool(String name, Map<String, Object> arguments, McpCallContext context)
            throws Exception {
        LOG.log(Level.FINE, "Executing editor tool: {0}", name);
        Map<String, Object> result = switch (name) {
            case "get_current_file_context" -> getCurrentFileContext(context);
            case "get_tabs" -> getTabs(context);
            case "open_pos" -> openPos(arguments, context);
            default -> throw new IllegalArgumentException("Unknown tool: " + name);
        };
        if ("error".equals(result.get("status"))) {
            LOG.log(Level.WARNING, "Editor tool {0} failed: {1}", new Object[]{name, result.get("message")});
        } else {
            LOG.log(Level.FINE, "Editor tool {0} succeeded", name);
        }
        return result;
    }

    private Map<String, Object> getCurrentFileContext(McpCallContext context) throws Exception {
        Map<String, Object>[] result = new Map[1];
        SwingUtilities.invokeAndWait(() -> {
            JTextComponent pane = EditorRegistry.lastFocusedComponent();
            if (pane == null) {
                result[0] = ToolResult.error("No active editor");
                return;
            }
            Document doc = pane.getDocument();
            Object source = doc.getProperty(Document.StreamDescriptionProperty);
            FileObject fo = source instanceof DataObject data ? data.getPrimaryFile()
                    : source instanceof FileObject fileObject ? fileObject : null;
            File file = fo != null ? FileUtil.toFile(fo) : null;
            if (file == null || !ProjectPathGuard.isAllowed(file.getAbsolutePath(), context)) {
                result[0] = ToolResult.error(context.workspace() == null
                        ? "Current editor file is outside any open project or has no local path"
                        : "Current editor file is outside the open projects in " + context.workspace()
                        + " or has no local path");
                return;
            }
            Map<String, Object> ctx = new LinkedHashMap<>();
            ctx.put("filePath", file.getAbsolutePath());
            ctx.put("fileName", fo.getNameExt());
            ctx.put("mimeType", fo.getMIMEType());
            int caret = pane.getCaretPosition();
            javax.swing.text.Element lines = doc.getDefaultRootElement();
            int line = lines.getElementIndex(caret);
            ctx.put("cursorPosition", caret);
            ctx.put("line", line + 1);
            ctx.put("column", caret - lines.getElement(line).getStartOffset() + 1);
            ctx.put("documentLength", doc.getLength());
            String selectedText = pane.getSelectedText();
            if (selectedText != null && !selectedText.isEmpty()) {
                ctx.put("selectedText", selectedText);
                ctx.put("selectionStart", pane.getSelectionStart());
                ctx.put("selectionEnd", pane.getSelectionEnd());
            }
            ctx.put("status", "ok");
            result[0] = ctx;
        });
        return result[0];
    }

    private Map<String, Object> getTabs(McpCallContext context) throws Exception {
        List<String> paths = new ArrayList<>();
        SwingUtilities.invokeAndWait(() -> {
            for (TopComponent tc : TopComponent.getRegistry().getOpened()) {
                EditorCookie ec = tc.getLookup().lookup(EditorCookie.class);
                if (ec != null) {
                    FileObject fo = tc.getLookup().lookup(FileObject.class);
                    if (fo != null) {
                        File file = FileUtil.toFile(fo);
                        if (file != null) {
                            String filePath = file.getAbsolutePath();
                            if (ProjectPathGuard.isAllowed(filePath, context)) {
                                paths.add(filePath);
                            }
                        }
                    }
                }
            }
        });
        return ToolResult.ok("tabs", paths);
    }

    private Map<String, Object> openPos(Map<String, Object> arguments, McpCallContext context) throws Exception {
        String filePath = (String) arguments.get("filePath");
        if (filePath == null || filePath.isBlank()) {
            return ToolResult.error("filePath is required");
        }
        if (!ProjectPathGuard.isAllowed(filePath, context)) {
            return ProjectPathGuard.outsideError(filePath, context);
        }
        Number lineNum = (Number) arguments.get("line");
        if (lineNum == null) {
            return ToolResult.error("line is required");
        }
        Boolean focus = (Boolean) arguments.getOrDefault("focus", Boolean.FALSE);

        File requestedFile = new File(filePath).getCanonicalFile();
        FileObject fo = FileUtil.toFileObject(requestedFile);
        if (fo == null) {
            return ToolResult.error("File not found: " + filePath);
        }
        DataObject data = DataObject.find(fo);
        LineCookie lc = data.getLookup().lookup(LineCookie.class);
        if (lc == null) {
            return ToolResult.error("Cannot open file in editor: " + filePath);
        }
        Line.Set lineSet = lc.getLineSet();
        Line line = lineSet.getOriginal(Math.max(0, lineNum.intValue() - 1));

        Line.ShowVisibilityType visibility = Boolean.TRUE.equals(focus)
                ? Line.ShowVisibilityType.FOCUS
                : Line.ShowVisibilityType.NONE;
        SwingUtilities.invokeLater(() -> {
            line.show(Line.ShowOpenType.OPEN, visibility);
        });
        return ToolResult.ok();
    }
}
