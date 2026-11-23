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
package org.netbeans.modules.acp.mcp.java;

import com.sun.source.tree.ClassTree;
import com.sun.source.tree.MemberSelectTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.VariableTree;
import com.sun.source.util.SourcePositions;
import com.sun.source.util.TreePath;
import java.io.IOException;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.lang.model.SourceVersion;
import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.Modifier;
import org.netbeans.api.java.source.CompilationInfo;
import org.netbeans.api.java.source.JavaSource;
import org.netbeans.api.java.source.TreePathHandle;
import org.netbeans.api.java.source.TreeUtilities;
import org.netbeans.modules.acp.mcp.spi.McpCallContext;
import org.netbeans.modules.acp.mcp.spi.McpToolProvider;
import org.netbeans.modules.acp.mcp.spi.ProjectPathGuard;
import org.netbeans.modules.acp.mcp.spi.ToolArguments;
import org.netbeans.modules.acp.mcp.spi.ToolResult;
import org.netbeans.modules.acp.mcp.tools.refactoring.RefactoringExecution;
import org.netbeans.modules.refactoring.api.RenameRefactoring;
import org.netbeans.modules.refactoring.java.api.EncapsulateFieldRefactoring;
import org.netbeans.modules.refactoring.java.api.InlineRefactoring;
import org.openide.filesystems.FileObject;
import org.openide.util.lookup.Lookups;
import org.openide.util.lookup.ServiceProvider;

@ServiceProvider(service = McpToolProvider.class)
public final class JavaRefactoringToolProvider implements McpToolProvider {

    private static final Set<String> TOOLS = Set.of(
            "rename_symbol", "find_symbol_usages", "inline_symbol", "encapsulate_field");
    /** The kinds of symbols the tools act on. */
    private static final Set<ElementKind> SYMBOL_KINDS = EnumSet.of(
            ElementKind.CLASS, ElementKind.INTERFACE, ElementKind.ENUM, ElementKind.RECORD,
            ElementKind.ANNOTATION_TYPE, ElementKind.METHOD, ElementKind.CONSTRUCTOR,
            ElementKind.FIELD, ElementKind.ENUM_CONSTANT, ElementKind.LOCAL_VARIABLE, ElementKind.PARAMETER);

    @Override
    public boolean isEnabledByDefault() {
        return false;
    }

    @Override
    public List<McpToolDefinition> getTools(McpCallContext context) {
        List<McpToolDefinition> tools = new ArrayList<>();

        tools.add(new McpToolDefinition(
                "rename_symbol",
                "Rename a Java symbol (class, method, field, variable, parameter) at a given position in a source file. "
                + "Updates all references across the project.",
                positionSchema(Map.of(
                        "newName", Map.of("type", "string",
                                "description", "New name for the symbol"),
                        "searchInComments", Map.of("type", "boolean",
                                "description", "Also rename occurrences in comments and strings (default false)")),
                        "newName")));

        tools.add(new McpToolDefinition(
                "find_symbol_usages",
                "Find all usages of a Java symbol (class, method, field, variable) at a given position. "
                + "Returns file paths, line content, and position for each usage.",
                positionSchema(Map.of(
                        "searchInComments", Map.of("type", "boolean",
                                "description", "Also search in comments and strings (default false)")))));

        tools.add(new McpToolDefinition(
                "inline_symbol",
                "Inline a Java variable, method, or constant at the given position. "
                + "Replaces all references with the element's value or body.",
                positionSchema(Map.of())));

        tools.add(new McpToolDefinition(
                "encapsulate_field",
                "Encapsulate a Java field by generating getter and setter methods, and replacing "
                + "all direct field accesses with accessor calls.",
                positionSchema(Map.of(
                        "getterName", Map.of("type", "string",
                                "description", "Custom getter name (default: auto-generated from field name)"),
                        "setterName", Map.of("type", "string",
                                "description", "Custom setter name (optional, auto-generated only for non-final fields)")))));

        return tools;
    }

    /**
     * The schema of a tool acting on the symbol at a position: the file, the
     * position as a line and a column or as an offset, and further properties.
     */
    private static Map<String, Object> positionSchema(Map<String, Object> properties, String... required) {
        Map<String, Object> all = new LinkedHashMap<>();
        all.put("filePath", Map.of("type", "string",
                "description", "Path to the Java source file, absolute or relative to the workspace"));
        all.put("line", Map.of("type", "integer", "minimum", 1,
                "description", "1-based source line containing the symbol; supply line and column together or use offset"));
        all.put("column", Map.of("type", "integer", "minimum", 1,
                "description", "1-based UTF-16 column of a character of the symbol's name; tabs count as one character"));
        all.put("offset", Map.of("type", "integer", "minimum", 0,
                "description", "0-based UTF-16 offset of a character of the symbol's name in the editor source; "
                + "supply either offset or line and column"));
        all.putAll(properties);
        List<String> requiredProperties = new ArrayList<>(List.of("filePath"));
        requiredProperties.addAll(List.of(required));
        return Map.of("type", "object", "properties", all, "required", requiredProperties);
    }

    @Override
    public Map<String, Object> executeTool(String name, Map<String, Object> arguments, McpCallContext context)
            throws Exception {
        if (!TOOLS.contains(name)) {
            throw new IllegalArgumentException("Unknown tool: " + name);
        }
        String filePath = ToolArguments.requireString(arguments, "filePath");
        // Finding usages reads; the other tools change the file, so it may not be in a Git directory.
        Map<String, Object> guardError = "find_symbol_usages".equals(name)
                ? ProjectPathGuard.requireAllowed(context, filePath)
                : ProjectPathGuard.requireChangeable(context, filePath);
        if (guardError != null) {
            return guardError;
        }
        try {
            return switch (name) {
                case "rename_symbol" -> doRenameSymbol(filePath, arguments, context);
                case "find_symbol_usages" -> doFindSymbolUsages(filePath, arguments, context);
                case "inline_symbol" -> doInlineSymbol(filePath, arguments, context);
                case "encapsulate_field" -> doEncapsulateField(filePath, arguments, context);
                default -> throw new IllegalArgumentException("Unknown tool: " + name);
            };
        } catch (InvalidPositionException ex) {
            return ToolResult.error(ex.getMessage());
        }
    }

    private Map<String, Object> doRenameSymbol(String filePath, Map<String, Object> args, McpCallContext context)
            throws IOException {
        String newName = identifier(args, "newName");
        if (newName == null) {
            throw new IllegalArgumentException("newName is required");
        }
        Symbol symbol = symbolAt(filePath, SourcePosition.from(args), context);

        RenameRefactoring refactoring = new RenameRefactoring(Lookups.singleton(symbol.handle()));
        refactoring.setNewName(newName);
        refactoring.setSearchInComments(ToolArguments.flag(args, "searchInComments"));

        return RefactoringExecution.execute(refactoring, context, "Rename " + symbol.name() + " to " + newName);
    }

    private Map<String, Object> doFindSymbolUsages(String filePath, Map<String, Object> args, McpCallContext context)
            throws IOException {
        Symbol symbol = symbolAt(filePath, SourcePosition.from(args), context);
        return RefactoringExecution.findUsages(List.of(Lookups.singleton(symbol.handle())),
                ToolArguments.flag(args, "searchInComments"), context, "Find Usages of " + symbol.name());
    }

    private Map<String, Object> doInlineSymbol(String filePath, Map<String, Object> args, McpCallContext context)
            throws IOException {
        Symbol symbol = symbolAt(filePath, SourcePosition.from(args), context);
        InlineRefactoring.Type type = switch (symbol.kind()) {
            case METHOD -> InlineRefactoring.Type.METHOD;
            case LOCAL_VARIABLE -> InlineRefactoring.Type.TEMP;
            case FIELD -> symbol.modifiers().contains(Modifier.STATIC) && symbol.modifiers().contains(Modifier.FINAL)
                    ? InlineRefactoring.Type.CONSTANT
                    : InlineRefactoring.Type.UNSUPPORTED;
            default -> InlineRefactoring.Type.UNSUPPORTED;
        };
        if (type == InlineRefactoring.Type.UNSUPPORTED) {
            return ToolResult.error("Cannot inline " + symbol.name() + ": only a method, a local variable "
                    + "or a static final field can be inlined");
        }
        return RefactoringExecution.execute(new InlineRefactoring(symbol.handle(), type), context,
                "Inline " + symbol.name());
    }

    private Map<String, Object> doEncapsulateField(String filePath, Map<String, Object> args, McpCallContext context)
            throws IOException {
        String getterName = identifier(args, "getterName");
        String setterName = identifier(args, "setterName");
        Symbol symbol = symbolAt(filePath, SourcePosition.from(args), context);
        if (symbol.kind() != ElementKind.FIELD) {
            return ToolResult.error(symbol.name() + " is not a field");
        }

        String fieldName = symbol.name();
        String capitalized = Character.toUpperCase(fieldName.charAt(0)) + fieldName.substring(1);
        if (getterName == null) {
            getterName = "get" + capitalized;
        }
        if (symbol.modifiers().contains(Modifier.FINAL)) {
            if (setterName != null) {
                return ToolResult.error(fieldName + " is final: it can have no setter");
            }
        } else if (setterName == null) {
            setterName = "set" + capitalized;
        }
        EncapsulateFieldRefactoring refactoring = new EncapsulateFieldRefactoring(symbol.handle());
        refactoring.setGetterName(getterName);
        refactoring.setSetterName(setterName);
        refactoring.setMethodModifiers(EnumSet.of(Modifier.PUBLIC));
        refactoring.setFieldModifiers(EnumSet.of(Modifier.PRIVATE));
        refactoring.setAlwaysUseAccessors(true);

        return RefactoringExecution.execute(refactoring, context, "Encapsulate " + fieldName);
    }

    /** An optional argument that must be a Java identifier. */
    private static String identifier(Map<String, Object> args, String name) {
        String value = ToolArguments.string(args, name);
        if (value != null && (!SourceVersion.isIdentifier(value) || SourceVersion.isKeyword(value))) {
            throw new IllegalArgumentException(name + " must be a Java identifier: " + value);
        }
        return value;
    }

    /** The symbol a tool acts on. */
    record Symbol(TreePathHandle handle, ElementKind kind, Set<Modifier> modifiers, String name) {
    }

    /**
     * The symbol whose name is at the position.
     *
     * @throws InvalidPositionException if the file is not a Java source, the
     *         position is outside it, or no symbol's name is there
     */
    private static Symbol symbolAt(String filePath, SourcePosition position, McpCallContext context)
            throws IOException {
        FileObject fo = RefactoringExecution.fileObject(filePath, context);
        if (fo == null) {
            throw new InvalidPositionException("Java file not found: " + filePath);
        }
        JavaSource js = JavaSource.forFileObject(fo);
        if (js == null) {
            throw new InvalidPositionException("Not a Java source file: " + filePath);
        }
        Symbol[] symbol = new Symbol[1];
        InvalidPositionException[] invalid = new InvalidPositionException[1];
        js.runUserActionTask(cc -> {
            cc.toPhase(JavaSource.Phase.RESOLVED);
            int offset;
            try {
                offset = position.toOffset(cc.getText());
            } catch (InvalidPositionException ex) {
                invalid[0] = ex;
                return;
            }
            TreePath path = symbolPath(cc, offset);
            if (path != null) {
                Element element = cc.getTrees().getElement(path);
                symbol[0] = new Symbol(TreePathHandle.create(path, cc), element.getKind(),
                        Set.copyOf(element.getModifiers()), element.getSimpleName().toString());
            }
        }, true);
        if (invalid[0] != null) {
            throw invalid[0];
        }
        if (symbol[0] == null) {
            throw new InvalidPositionException("No Java symbol at the requested position: give the position "
                    + "of a character of the name of a class, method, field, variable or parameter");
        }
        return symbol[0];
    }

    /**
     * The path of the symbol whose name holds the character at the offset: an
     * identifier, the name of a member select, or the name of a declaration.
     * Anywhere else, such as a keyword, a literal or blanks inside a method,
     * there is none: the enclosing declaration is not meant.
     *
     * @return the path, or {@code null} if no symbol's name is there
     */
    static TreePath symbolPath(CompilationInfo info, int offset) {
        // pathFor(p) is the innermost tree holding the character before p.
        TreePath path = info.getTreeUtilities().pathFor(offset + 1);
        if (path == null) {
            return null;
        }
        Tree leaf = path.getLeaf();
        TreeUtilities trees = info.getTreeUtilities();
        int[] name = switch (leaf.getKind()) {
            case IDENTIFIER -> {
                SourcePositions positions = info.getTrees().getSourcePositions();
                yield new int[]{(int) positions.getStartPosition(info.getCompilationUnit(), leaf),
                    (int) positions.getEndPosition(info.getCompilationUnit(), leaf)};
            }
            case MEMBER_SELECT -> trees.findNameSpan((MemberSelectTree) leaf);
            case CLASS, INTERFACE, ENUM, RECORD, ANNOTATION_TYPE -> trees.findNameSpan((ClassTree) leaf);
            case METHOD -> trees.findNameSpan((MethodTree) leaf);
            case VARIABLE -> trees.findNameSpan((VariableTree) leaf);
            default -> null;
        };
        if (name == null || offset < name[0] || offset >= name[1]) {
            return null;
        }
        Element element = info.getTrees().getElement(path);
        return element != null && SYMBOL_KINDS.contains(element.getKind()) ? path : null;
    }

    private static final class InvalidPositionException extends IllegalArgumentException {
        InvalidPositionException(String message) {
            super(message);
        }
    }

    record SourcePosition(Integer offset, Integer line, Integer column) {
        static SourcePosition from(Map<String, Object> args) {
            boolean hasOffset = args.containsKey("offset");
            boolean hasLine = args.containsKey("line");
            boolean hasColumn = args.containsKey("column");
            if (hasOffset == (hasLine || hasColumn) || hasLine != hasColumn) {
                throw new InvalidPositionException("Provide either offset or both line and column");
            }
            if (hasOffset) {
                return new SourcePosition(integer(args, "offset", 0), null, null);
            }
            return new SourcePosition(null, integer(args, "line", 1),
                    integer(args, "column", 1));
        }

        private static int integer(Map<String, Object> args, String name, int minimum) {
            try {
                return ToolArguments.requireInteger(args, name, minimum);
            } catch (IllegalArgumentException ex) {
                throw new InvalidPositionException(ex.getMessage());
            }
        }

        int toOffset(String text) {
            if (offset != null) {
                if (offset > text.length()) {
                    throw new InvalidPositionException("offset is outside the source file");
                }
                return offset;
            }
            int start = 0;
            for (int currentLine = 1; currentLine < line; currentLine++) {
                int newline = text.indexOf('\n', start);
                if (newline < 0) {
                    throw new InvalidPositionException("line is outside the source file");
                }
                start = newline + 1;
            }
            int end = text.indexOf('\n', start);
            if (end < 0) {
                end = text.length();
            }
            if (end > start && text.charAt(end - 1) == '\r') {
                end--;
            }
            long result = (long) start + column - 1;
            if (result > end) {
                throw new InvalidPositionException("column is outside the source line");
            }
            return (int) result;
        }
    }
}
