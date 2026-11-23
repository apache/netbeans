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

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.netbeans.api.project.Project;
import org.netbeans.api.project.ui.OpenProjects;
import org.netbeans.junit.NbTestCase;
import org.netbeans.modules.acp.mcp.spi.McpCallContext;
import org.netbeans.modules.acp.mcp.spi.McpToolProvider;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;
import org.openide.util.Lookup;

public class ProjectToolProviderTest extends NbTestCase {

    private ProjectToolProvider provider;

    public ProjectToolProviderTest(String name) {
        super(name);
    }

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        provider = new ProjectToolProvider();
    }

    public void testIsEnabledByDefault() {
        assertTrue(provider.isEnabledByDefault());
    }

    public void testToolCount() {
        List<McpToolProvider.McpToolDefinition> tools = provider.getTools(McpCallContext.OPEN_PROJECTS);
        assertEquals(2, tools.size());
    }

    public void testToolNames() {
        Set<String> names = provider.getTools(McpCallContext.OPEN_PROJECTS).stream()
                .map(McpToolProvider.McpToolDefinition::name)
                .collect(Collectors.toSet());
        assertTrue(names.contains("list_projects"));
        assertTrue(names.contains("get_ide_info"));
    }

    public void testToolDefinitionsHaveDescriptions() {
        for (McpToolProvider.McpToolDefinition tool : provider.getTools(McpCallContext.OPEN_PROJECTS)) {
            assertNotNull("Tool " + tool.name() + " should have a description", tool.description());
            assertFalse("Tool " + tool.name() + " description should not be empty",
                    tool.description().isEmpty());
        }
    }

    public void testToolDefinitionsHaveSchemas() {
        for (McpToolProvider.McpToolDefinition tool : provider.getTools(McpCallContext.OPEN_PROJECTS)) {
            Map<String, Object> schema = tool.inputSchema();
            assertNotNull("Tool " + tool.name() + " should have a schema", schema);
            assertEquals("object", schema.get("type"));
        }
    }

    public void testUnknownToolThrows() {
        try {
            provider.executeTool("nonexistent", Map.of(), McpCallContext.OPEN_PROJECTS);
            fail("Expected IllegalArgumentException");
        } catch (IllegalArgumentException ex) {
            assertTrue(ex.getMessage().contains("nonexistent"));
        } catch (Exception ex) {
            fail("Expected IllegalArgumentException, got " + ex.getClass().getSimpleName());
        }
    }

    public void testListProjectsKeepsToTheWorkspace() throws Exception {
        Path root = getWorkDir().toPath().toRealPath();
        Path a = Files.createDirectories(root.resolve("a"));
        Path b = Files.createDirectories(root.resolve("b"));
        Project[] projects = {project(a), project(b)};
        OpenProjects.getDefault().open(projects, false);
        try {
            assertEquals(List.of(a.toString(), b.toString()),
                    provider.executeTool("list_projects", Map.of(), McpCallContext.OPEN_PROJECTS).get("projects"));
            McpCallContext inA = new McpCallContext(a.resolve("src"), List.of(), Set.of(), false);
            assertEquals("the project containing the workspace", List.of(a.toString()),
                    provider.executeTool("list_projects", Map.of(), inA).get("projects"));
        } finally {
            OpenProjects.getDefault().close(projects);
        }
    }

    private static Project project(Path dir) {
        FileObject fo = FileUtil.toFileObject(dir.toFile());
        return new Project() {
            @Override
            public FileObject getProjectDirectory() {
                return fo;
            }

            @Override
            public Lookup getLookup() {
                return Lookup.EMPTY;
            }
        };
    }

    public void testGetIdeInfoReturnsProperties() throws Exception {
        Map<String, Object> result = provider.executeTool("get_ide_info", Map.of(), McpCallContext.OPEN_PROJECTS);
        assertEquals("ok", result.get("status"));
        assertNotNull(result.get("java"));
        assertNotNull(result.get("os"));
        assertNotNull(result.get("encoding"));
    }
}
