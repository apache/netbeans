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
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.swing.SwingUtilities;
import javax.swing.text.Document;
import javax.swing.text.Element;
import javax.swing.text.JTextComponent;
import org.netbeans.api.editor.EditorRegistry;
import org.netbeans.modules.acp.mcp.spi.McpCallContext;
import org.netbeans.modules.acp.mcp.spi.McpToolProvider;
import org.netbeans.modules.acp.mcp.spi.ProjectPathGuard;
import org.netbeans.modules.acp.mcp.spi.ToolArguments;
import org.netbeans.modules.acp.mcp.spi.ToolResult;
import org.openide.cookies.EditorCookie;
import org.openide.cookies.LineCookie;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;
import org.openide.loaders.DataObject;
import org.openide.text.Line;
import org.openide.util.Mutex;
import org.openide.util.lookup.ServiceProvider;
import org.openide.windows.TopComponent;

@ServiceProvider(service = McpToolProvider.class)
public final class EditorToolProvider implements McpToolProvider {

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
        return switch (name) {
            case "get_current_file_context" -> getCurrentFileContext(context);
            case "get_tabs" -> getTabs(context);
            case "open_pos" -> openPos(arguments, context);
            default -> throw new IllegalArgumentException("Unknown tool: " + name);
        };
    }

    /**
     * What the focused editor shows, read on the event thread. Whether the
     * client may see the file is checked after, off the event thread: it
     * reads the disk.
     */
    private Map<String, Object> getCurrentFileContext(McpCallContext context) throws Exception {
        Map<String, Object> ctx = Mutex.EVENT.readAccess((Mutex.ExceptionAction<Map<String, Object>>) () -> {
            JTextComponent pane = EditorRegistry.lastFocusedComponent();
            if (pane == null) {
                return null;
            }
            Document doc = pane.getDocument();
            Object source = doc.getProperty(Document.StreamDescriptionProperty);
            FileObject fo = source instanceof DataObject data ? data.getPrimaryFile()
                    : source instanceof FileObject fileObject ? fileObject : null;
            File file = fo != null ? FileUtil.toFile(fo) : null;
            Map<String, Object> state = new LinkedHashMap<>();
            state.put("filePath", file == null ? null : file.getAbsolutePath());
            if (file == null) {
                return state;
            }
            state.put("fileName", fo.getNameExt());
            state.put("mimeType", fo.getMIMEType());
            int caret = pane.getCaretPosition();
            Element lines = doc.getDefaultRootElement();
            int line = lines.getElementIndex(caret);
            state.put("cursorPosition", caret);
            state.put("line", line + 1);
            state.put("column", caret - lines.getElement(line).getStartOffset() + 1);
            state.put("documentLength", doc.getLength());
            String selectedText = pane.getSelectedText();
            if (selectedText != null && !selectedText.isEmpty()) {
                state.put("selectedText", selectedText);
                state.put("selectionStart", pane.getSelectionStart());
                state.put("selectionEnd", pane.getSelectionEnd());
            }
            return state;
        });
        if (ctx == null) {
            return ToolResult.error("No active editor");
        }
        String filePath = (String) ctx.get("filePath");
        if (filePath == null || !ProjectPathGuard.isAllowed(filePath, context)) {
            return ToolResult.error(context.workspace() == null
                    ? "Current editor file is outside any open project or has no local path"
                    : "Current editor file is outside the open projects in " + context.workspace()
                    + " or has no local path");
        }
        ctx.put("status", "ok");
        return ctx;
    }

    /** The files of the open editor tabs, each once, that the client may see. */
    private Map<String, Object> getTabs(McpCallContext context) throws Exception {
        Set<String> files = Mutex.EVENT.readAccess((Mutex.ExceptionAction<Set<String>>) () -> {
            Set<String> open = new LinkedHashSet<>();
            for (TopComponent tc : TopComponent.getRegistry().getOpened()) {
                if (tc.getLookup().lookup(EditorCookie.class) == null) {
                    continue;
                }
                FileObject fo = tc.getLookup().lookup(FileObject.class);
                if (fo == null) {
                    DataObject data = tc.getLookup().lookup(DataObject.class);
                    fo = data == null ? null : data.getPrimaryFile();
                }
                File file = fo == null ? null : FileUtil.toFile(fo);
                if (file != null) {
                    // A cloned editor shows the same file in a second tab.
                    open.add(file.getAbsolutePath());
                }
            }
            return open;
        });
        List<String> paths = new ArrayList<>();
        for (String file : files) {
            if (ProjectPathGuard.isAllowed(file, context)) {
                paths.add(file);
            }
        }
        return ToolResult.ok("tabs", paths);
    }

    private Map<String, Object> openPos(Map<String, Object> arguments, McpCallContext context) throws Exception {
        String filePath = ToolArguments.requireString(arguments, "filePath");
        if (!ProjectPathGuard.isAllowed(filePath, context)) {
            return ProjectPathGuard.outsideError(filePath, context);
        }
        int lineNumber = ToolArguments.requireInteger(arguments, "line", 1);
        boolean focus = ToolArguments.flag(arguments, "focus");

        FileObject fo = FileUtil.toFileObject(ProjectPathGuard.resolve(filePath, context));
        if (fo == null) {
            return ToolResult.error("File not found: " + filePath);
        }
        DataObject data = DataObject.find(fo);
        LineCookie lc = data.getLookup().lookup(LineCookie.class);
        if (lc == null) {
            return ToolResult.error("Cannot open file in editor: " + filePath);
        }
        Line.Set lineSet = lc.getLineSet();
        Line line;
        try {
            line = lineSet.getOriginal(lineNumber - 1);
        } catch (IndexOutOfBoundsException ex) {
            return ToolResult.error("line " + lineNumber + " is outside " + filePath);
        }

        Line.ShowVisibilityType visibility = focus
                ? Line.ShowVisibilityType.FOCUS
                : Line.ShowVisibilityType.NONE;
        SwingUtilities.invokeLater(() -> {
            line.show(Line.ShowOpenType.OPEN, visibility);
        });
        return ToolResult.ok();
    }
}
