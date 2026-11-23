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

import java.io.File;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import javax.swing.event.ChangeListener;
import javax.lang.model.element.Element;
import org.netbeans.api.java.classpath.ClassPath;
import org.netbeans.api.java.classpath.GlobalPathRegistry;
import org.netbeans.api.java.source.JavaSource;
import org.netbeans.api.java.source.SourceUtilsTestUtil;
import org.netbeans.api.project.Project;
import org.netbeans.api.project.ProjectManager;
import org.netbeans.api.project.SourceGroup;
import org.netbeans.api.project.Sources;
import org.netbeans.api.project.ui.OpenProjects;
import org.netbeans.junit.NbTestCase;
import org.netbeans.modules.acp.mcp.spi.McpCallContext;
import org.netbeans.modules.parsing.api.indexing.IndexingManager;
import org.netbeans.modules.parsing.impl.indexing.RepositoryUpdater;
import org.netbeans.spi.java.classpath.support.ClassPathSupport;
import org.netbeans.spi.project.ProjectFactory;
import org.netbeans.spi.project.ProjectState;
import org.netbeans.spi.project.support.GenericSources;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;
import org.openide.util.Lookup;
import org.openide.util.lookup.Lookups;

/**
 * The Java tools on a parsed source: a position acts on the symbol whose name
 * is there, never on the declaration around it. A class of its own: the Java
 * infrastructure replaces the default lookup of the JVM.
 */
public class JavaSymbolTest extends NbTestCase {

    private static final String CODE = """
            package p;
            public class A {
                private int count;
                public int m() {
                    int local = count;
                    return local + 1;
                }
                void n() { m(); }
            }
            """;

    private FileObject source;
    private McpCallContext context;
    private Project project;
    private ClassPath[] sourcePath;
    /** The folder of the test's project, once created. */
    private static volatile FileObject projectDirectory;

    public JavaSymbolTest(String name) {
        super(name);
    }

    /** The refactorings act on open projects only. */
    private static final class TestProjectFactory implements ProjectFactory {

        @Override
        public boolean isProject(FileObject directory) {
            return directory.equals(projectDirectory);
        }

        @Override
        public Project loadProject(FileObject directory, ProjectState state) {
            if (!isProject(directory)) {
                return null;
            }
            return new Project() {
                @Override
                public FileObject getProjectDirectory() {
                    return directory;
                }

                @Override
                public Lookup getLookup() {
                    Project project = this;
                    return Lookups.singleton(new Sources() {
                        @Override
                        public SourceGroup[] getSourceGroups(String type) {
                            // JavaProjectConstants.SOURCES_TYPE_JAVA
                            return "java".equals(type) ? new SourceGroup[]{GenericSources.group(project,
                                directory.getFileObject("src"), "src", "Sources", null, null)} : new SourceGroup[0];
                        }

                        @Override
                        public void addChangeListener(ChangeListener listener) {
                        }

                        @Override
                        public void removeChangeListener(ChangeListener listener) {
                        }
                    });
                }
            };
        }

        @Override
        public void saveProject(Project project) {
        }
    }

    @Override
    @SuppressWarnings("deprecation") // as the Java modules' own tests
    protected void setUp() throws Exception {
        // As the refactoring tests: the generated layers register the Java editor kit.
        SourceUtilsTestUtil.prepareTest(new String[]{
            "org/netbeans/modules/openide/loaders/layer.xml",
            "org/netbeans/modules/java/source/resources/layer.xml",
            "org/netbeans/modules/java/editor/resources/layer.xml",
            "META-INF/generated-layer.xml"}, new TestProjectFactory());
        FileUtil.setMIMEType("java", "text/x-java");
        clearWorkDir();
        File work = getWorkDir();
        FileObject root = FileUtil.toFileObject(work);
        projectDirectory = root;
        FileObject src = root.createFolder("src");
        SourceUtilsTestUtil.prepareTest(src, root.createFolder("build"), root.createFolder("cache"));
        source = FileUtil.createData(src, "p/A.java");
        write(CODE);

        project = ProjectManager.getDefault().findProject(root);
        assertNotNull(project);
        OpenProjects.getDefault().open(new Project[]{project}, false);
        OpenProjects.getDefault().openProjects().get();
        sourcePath = new ClassPath[]{ClassPathSupport.createClassPath(src)};
        GlobalPathRegistry.getDefault().register(ClassPath.SOURCE, sourcePath);
        RepositoryUpdater.getDefault().start(true);
        IndexingManager.getDefault().refreshIndexAndWait(src.toURL(), null, true);
        context = new McpCallContext(FileUtil.toFile(root).toPath(), List.of(), Set.of());
    }

    @Override
    protected void tearDown() throws Exception {
        GlobalPathRegistry.getDefault().unregister(ClassPath.SOURCE, sourcePath);
        OpenProjects.getDefault().close(new Project[]{project});
        CountDownLatch stopped = new CountDownLatch(1);
        RepositoryUpdater.getDefault().stop(stopped::countDown);
        stopped.await();
        super.tearDown();
    }

    public void testOnlyANameIsASymbol() throws Exception {
        assertEquals("FIELD count", symbolAt(index("count;")));
        assertEquals("FIELD count", symbolAt(index("count;") + 2));
        assertEquals("FIELD count", symbolAt(index("= count") + 2));
        assertEquals("LOCAL_VARIABLE local", symbolAt(index("local =")));
        assertEquals("METHOD m", symbolAt(index("m() {")));
        assertEquals("METHOD m", symbolAt(index("m(); }")));
        assertEquals("CLASS A", symbolAt(index("A {")));

        assertNull("A keyword", symbolAt(index("return")));
        assertNull("A literal", symbolAt(index("1;")));
        assertNull("An operator", symbolAt(index("+ 1")));
        assertNull("A primitive type", symbolAt(index("int local")));
        assertNull("Blanks in the body of m", symbolAt(index("int local") - 1));
        assertNull("After the name of m", symbolAt(index("() {")));
        assertNull("A modifier", symbolAt(index("public int m")));
    }

    public void testRenameAtAName() throws Exception {
        Map<String, Object> result = tool("rename_symbol", index("local ="), Map.of("newName", "total"));

        assertEquals(result.toString(), "ok", result.get("status"));
        assertEquals(CODE.replace("local", "total"), text());
    }

    /** A position inside m that is not a name changes nothing, rather than m. */
    public void testNoSymbolChangesNothing() throws Exception {
        for (String tool : List.of("rename_symbol", "inline_symbol", "find_symbol_usages", "encapsulate_field")) {
            Map<String, Object> result = tool(tool, index("return"), Map.of("newName", "renamed"));

            assertEquals(result.toString(), "error", result.get("status"));
            assertTrue(result.toString(), result.get("message").toString().startsWith("No Java symbol"));
            assertEquals(tool, CODE, text());
        }
    }

    /** The usages of a Java source are those of its types; other files are left to other languages. */
    public void testUsageSources() throws Exception {
        List<Lookup> sources = new JavaUsageSources().of(source);
        assertEquals(1, sources.size());
        org.netbeans.api.java.source.TreePathHandle type =
                sources.get(0).lookup(org.netbeans.api.java.source.TreePathHandle.class);
        assertNotNull(type);
        assertEquals(source, type.getFileObject());
        FileObject text = FileUtil.createData(source.getParent(), "notes.txt");
        assertEquals(List.of(), new JavaUsageSources().of(text));
        assertTrue("registered", Lookup.getDefault().lookupAll(
                org.netbeans.modules.acp.mcp.tools.refactoring.UsageSources.class).stream()
                .anyMatch(JavaUsageSources.class::isInstance));
    }

    /** The usages of the local variable of m, from the position of one of them. */
    public void testFindUsages() throws Exception {
        Map<String, Object> result = tool("find_symbol_usages", index("local + 1") + 2, Map.of());

        assertEquals(result.toString(), "ok", result.get("status"));
        assertEquals(result.toString(), 1, result.get("usageCount"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> usages = (List<Map<String, Object>>) result.get("usages");
        assertEquals(FileUtil.toFile(source).getAbsolutePath(), usages.get(0).get("file"));
        assertEquals(index("local + 1"), usages.get(0).get("startOffset"));
        assertEquals("return local + 1;", usages.get(0).get("displayText"));
        assertFalse(result.containsKey("outsideCount"));
    }

    public void testInvalidArguments() throws Exception {
        try {
            tool("rename_symbol", index("local ="), Map.of("newName", "not a name"));
            fail("A new name must be an identifier");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage(), expected.getMessage().startsWith("newName must be a Java identifier"));
        }
        Map<String, Object> notAField = tool("encapsulate_field", index("local ="), Map.of());
        assertEquals("local is not a field", notAField.get("message"));
        assertEquals(CODE, text());
    }

    private Map<String, Object> tool(String name, int offset, Map<String, Object> more) throws Exception {
        Map<String, Object> arguments = new java.util.HashMap<>(more);
        arguments.put("filePath", FileUtil.toFile(source).getAbsolutePath());
        arguments.put("offset", offset);
        return new JavaRefactoringToolProvider().executeTool(name, arguments, context);
    }

    private String symbolAt(int offset) throws Exception {
        String[] symbol = new String[1];
        JavaSource.forFileObject(source).runUserActionTask(cc -> {
            cc.toPhase(JavaSource.Phase.RESOLVED);
            var path = JavaRefactoringToolProvider.symbolPath(cc, offset);
            if (path != null) {
                Element element = cc.getTrees().getElement(path);
                symbol[0] = element.getKind() + " " + element.getSimpleName();
            }
        }, true);
        return symbol[0];
    }

    private static int index(String text) {
        int index = CODE.indexOf(text);
        assertTrue(text, index >= 0);
        return index;
    }

    private void write(String text) throws Exception {
        try (var out = source.getOutputStream()) {
            out.write(text.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }
    }

    private String text() throws Exception {
        return source.asText("UTF-8");
    }
}
