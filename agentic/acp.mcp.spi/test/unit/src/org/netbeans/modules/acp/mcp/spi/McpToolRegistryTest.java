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
package org.netbeans.modules.acp.mcp.spi;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import javax.swing.event.ChangeListener;
import org.netbeans.junit.NbTestCase;
import org.openide.util.test.MockLookup;

public class McpToolRegistryTest extends NbTestCase {

    public McpToolRegistryTest(String name) {
        super(name);
    }

    @Override
    protected void setUp() throws Exception {
        super.setUp();
    }

    public void testDisabledProviderIsSkipped() {
        MockLookup.setInstances(new DisabledProvider(), new EnabledProvider());
        McpToolRegistry.getInstance().refresh();
        List<McpToolProvider.McpToolDefinition> tools = McpToolRegistry.getInstance().getAllTools();

        Set<String> names = tools.stream()
                .map(McpToolProvider.McpToolDefinition::name)
                .collect(Collectors.toSet());
        assertTrue("Enabled tool should be present", names.contains("enabled_tool"));
        assertFalse("Disabled tool should not be present", names.contains("disabled_tool"));
    }

    public void testEnabledProviderIsIncluded() {
        MockLookup.setInstances(new EnabledProvider());
        McpToolRegistry.getInstance().refresh();
        List<McpToolProvider.McpToolDefinition> tools = McpToolRegistry.getInstance().getAllTools();

        Set<String> names = tools.stream()
                .map(McpToolProvider.McpToolDefinition::name)
                .collect(Collectors.toSet());
        assertTrue("enabled_tool should be present", names.contains("enabled_tool"));
    }

    public void testExecuteToolDelegatesToProvider() throws Exception {
        MockLookup.setInstances(new EnabledProvider());
        McpToolRegistry.getInstance().refresh();
        McpToolRegistry.getInstance().getAllTools();

        Map<String, Object> result = McpToolRegistry.getInstance().executeTool("enabled_tool", Map.of(), McpCallContext.OPEN_PROJECTS);
        assertEquals("ok", result.get("status"));
        assertEquals("executed", result.get("result"));
    }

    public void testExecuteUnknownToolThrows() {
        MockLookup.setInstances(new EnabledProvider());
        McpToolRegistry.getInstance().refresh();
        McpToolRegistry.getInstance().getAllTools();

        try {
            McpToolRegistry.getInstance().executeTool("no_such_tool", Map.of(), McpCallContext.OPEN_PROJECTS);
            fail("Expected IllegalArgumentException");
        } catch (IllegalArgumentException ex) {
            assertTrue(ex.getMessage().contains("no_such_tool"));
        } catch (Exception ex) {
            fail("Expected IllegalArgumentException, got " + ex.getClass().getSimpleName());
        }
    }

    public void testRefreshClearsCache() {
        MockLookup.setInstances(new EnabledProvider());
        McpToolRegistry.getInstance().refresh();
        List<McpToolProvider.McpToolDefinition> tools1 = McpToolRegistry.getInstance().getAllTools();
        Set<String> names1 = tools1.stream()
                .map(McpToolProvider.McpToolDefinition::name)
                .collect(Collectors.toSet());
        assertTrue(names1.contains("enabled_tool"));

        MockLookup.setInstances();
        McpToolRegistry.getInstance().refresh();
        List<McpToolProvider.McpToolDefinition> tools2 = McpToolRegistry.getInstance().getAllTools();
        Set<String> names2 = tools2.stream()
                .map(McpToolProvider.McpToolDefinition::name)
                .collect(Collectors.toSet());
        assertFalse("enabled_tool should be gone after refresh", names2.contains("enabled_tool"));
    }

    public void testProviderRegisteredLaterIsDiscovered() {
        MockLookup.setInstances(new EnabledProvider());
        McpToolRegistry.getInstance().refresh();
        assertFalse("other_tool should not be there yet", toolNames().contains("other_tool"));

        MockLookup.setInstances(new EnabledProvider(), new OtherProvider());
        assertTrue("a provider registered later should be picked up without an explicit refresh",
                toolNames().contains("other_tool"));
    }

    public void testChangeListenerNotifiedWhenProvidersChange() {
        MockLookup.setInstances(new EnabledProvider());
        McpToolRegistry.getInstance().refresh();
        McpToolRegistry.getInstance().getAllTools();

        int[] changes = new int[1];
        ChangeListener listener = evt -> changes[0]++;
        McpToolRegistry.getInstance().addChangeListener(listener);
        try {
            MockLookup.setInstances(new EnabledProvider(), new OtherProvider());
            assertTrue("listener should have been notified", changes[0] > 0);
        } finally {
            McpToolRegistry.getInstance().removeChangeListener(listener);
        }
    }

    public void testDuplicateToolNameKeepsTheFirstProvider() throws Exception {
        MockLookup.setInstances(new EnabledProvider(), new DuplicateProvider());
        McpToolRegistry.getInstance().refresh();

        List<McpToolProvider.McpToolDefinition> tools = McpToolRegistry.getInstance().getAllAvailableTools();
        long occurrences = tools.stream()
                .filter(tool -> "enabled_tool".equals(tool.name()))
                .count();
        assertEquals("a tool name must be listed only once", 1, occurrences);
        assertEquals("executed", McpToolRegistry.getInstance()
                .executeTool("enabled_tool", Map.of(), McpCallContext.OPEN_PROJECTS).get("result"));
    }

    public void testClientToolsComeFromTheContext() throws Exception {
        MockLookup.setInstances(new EnabledProvider(), new DuplicateProvider(), new WorkspaceProvider());
        McpToolRegistry.getInstance().refresh();
        McpCallContext context = new McpCallContext(Path.of("/work/space"), List.of(),
                Set.of("enabled_tool", "workspace_tool"));

        List<McpToolProvider.McpToolDefinition> tools = McpToolRegistry.getInstance().getTools(context);
        assertEquals(List.of("enabled_tool", "workspace_tool"),
                tools.stream().map(McpToolProvider.McpToolDefinition::name).toList());
        assertEquals("the owner's definition, not the duplicate's", "An enabled tool", tools.get(0).description());
        assertEquals("Works in " + Path.of("/work/space").toAbsolutePath(), tools.get(1).description());
        assertEquals(Path.of("/work/space").toAbsolutePath().toString(), McpToolRegistry.getInstance()
                .executeTool("workspace_tool", Map.of(), context).get("workspace"));

        McpCallContext narrower = new McpCallContext(null, List.of(), Set.of("workspace_tool"));
        assertEquals(List.of("workspace_tool"), McpToolRegistry.getInstance().getTools(narrower).stream()
                .map(McpToolProvider.McpToolDefinition::name).toList());
        assertEquals("Works in all open projects",
                McpToolRegistry.getInstance().getTools(narrower).get(0).description());
    }

    private static Set<String> toolNames() {
        return McpToolRegistry.getInstance().getAllTools().stream()
                .map(McpToolProvider.McpToolDefinition::name)
                .collect(Collectors.toSet());
    }

    /**
     * A provider is asked without the registry's lock: another thread can use
     * the registry meanwhile, and a catalog loaded across a refresh is not kept.
     */
    public void testProvidersRunWithoutTheRegistryLock() throws Exception {
        McpToolRegistry registry = McpToolRegistry.getInstance();
        CallingBackProvider provider = new CallingBackProvider();
        MockLookup.setInstances(provider, new EnabledProvider());
        registry.refresh();
        assertEquals(Set.of("enabled_tool", "calling_back_tool"), names(registry.getAllTools()));
        assertTrue("The other thread was not blocked", provider.otherThreadDone);
        // The first catalog was loaded across the other thread's refresh: it was not kept.
        int calls = provider.calls.get();
        registry.getAllTools();
        assertEquals(calls + 1, provider.calls.get());
        registry.getAllTools();
        assertEquals("Then the catalog is kept", calls + 1, provider.calls.get());
    }

    private static Set<String> names(List<McpToolProvider.McpToolDefinition> tools) {
        return tools.stream().map(McpToolProvider.McpToolDefinition::name).collect(Collectors.toSet());
    }

    /** On its first call, waits for another thread that refreshes the registry. */
    public static class CallingBackProvider implements McpToolProvider {

        final java.util.concurrent.atomic.AtomicInteger calls = new java.util.concurrent.atomic.AtomicInteger();
        volatile boolean otherThreadDone;

        @Override
        public List<McpToolDefinition> getTools(McpCallContext context) {
            if (calls.getAndIncrement() == 0) {
                Thread other = new Thread(() -> {
                    McpToolRegistry.getInstance().refresh();
                    otherThreadDone = true;
                });
                other.start();
                try {
                    other.join(10_000);
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                }
            }
            return List.of(new McpToolDefinition("calling_back_tool", "Calls back",
                    Map.of("type", "object", "properties", Map.of())));
        }

        @Override
        public Map<String, Object> executeTool(String name, Map<String, Object> arguments,
                McpCallContext context) {
            return ToolResult.ok();
        }
    }

    /** A provider that fails is left out; the others keep their tools. */
    public void testFailingProviderIsIsolated() throws Exception {
        McpToolRegistry registry = McpToolRegistry.getInstance();
        MockLookup.setInstances(new FailingProvider(), new EnabledProvider());
        registry.refresh();
        assertEquals(Set.of("enabled_tool"), names(registry.getAllTools()));
        assertEquals(Set.of("enabled_tool"), names(registry.getAllAvailableTools()));
        assertTrue(registry.isToolEnabledByDefault("enabled_tool"));
        assertEquals(List.of("Enabled"), List.copyOf(registry.getToolsByProvider().keySet()));
        McpCallContext context = new McpCallContext(null, List.of(), Set.of("enabled_tool"));
        assertEquals(Set.of("enabled_tool"), names(registry.getTools(context)));
        assertEquals("executed", registry.executeTool("enabled_tool", Map.of(), context).get("result"));
    }

    /** Duplicate tool names are left out of the tools by provider too. */
    public void testToolsByProviderKeepTheFirstOwner() {
        MockLookup.setInstances(new EnabledProvider(), new DuplicateProvider());
        McpToolRegistry.getInstance().refresh();
        assertEquals(Map.of("Enabled", List.of("enabled_tool")),
                McpToolRegistry.getInstance().getToolsByProvider().entrySet().stream().collect(Collectors.toMap(
                        Map.Entry::getKey, e -> e.getValue().stream().map(McpToolProvider.McpToolDefinition::name).toList())));
    }

    public static class FailingProvider implements McpToolProvider {
        @Override
        public List<McpToolDefinition> getTools(McpCallContext context) {
            throw new IllegalStateException("broken provider");
        }

        @Override
        public Map<String, Object> executeTool(String name, Map<String, Object> arguments,
                McpCallContext context) {
            throw new AssertionError();
        }
    }

    public static class EnabledProvider implements McpToolProvider {
        @Override
        public List<McpToolDefinition> getTools(McpCallContext context) {
            return List.of(new McpToolDefinition("enabled_tool", "An enabled tool",
                    Map.of("type", "object", "properties", Map.of())));
        }

        @Override
        public Map<String, Object> executeTool(String name, Map<String, Object> arguments,
                McpCallContext context) {
            return ToolResult.ok("result", "executed");
        }
    }

    public static class DisabledProvider implements McpToolProvider {
        @Override
        public boolean isEnabledByDefault() {
            return false;
        }

        @Override
        public List<McpToolDefinition> getTools(McpCallContext context) {
            return List.of(new McpToolDefinition("disabled_tool", "A disabled tool",
                    Map.of("type", "object", "properties", Map.of())));
        }

        @Override
        public Map<String, Object> executeTool(String name, Map<String, Object> arguments,
                McpCallContext context) {
            return ToolResult.ok("result", "should not run");
        }
    }

    public static class OtherProvider implements McpToolProvider {
        @Override
        public List<McpToolDefinition> getTools(McpCallContext context) {
            return List.of(new McpToolDefinition("other_tool", "Another tool",
                    Map.of("type", "object", "properties", Map.of())));
        }

        @Override
        public Map<String, Object> executeTool(String name, Map<String, Object> arguments,
                McpCallContext context) {
            return ToolResult.ok("result", "other");
        }
    }

    /** Describes and runs its tool according to the client's workspace. */
    public static class WorkspaceProvider implements McpToolProvider {
        @Override
        public List<McpToolDefinition> getTools(McpCallContext context) {
            return List.of(new McpToolDefinition("workspace_tool",
                    "Works in " + (context.workspace() == null ? "all open projects" : context.workspace()),
                    Map.of("type", "object", "properties", Map.of())));
        }

        @Override
        public Map<String, Object> executeTool(String name, Map<String, Object> arguments,
                McpCallContext context) {
            return ToolResult.ok("workspace", String.valueOf(context.workspace()));
        }
    }

    /** Claims a tool name that {@link EnabledProvider} already provides. */
    public static class DuplicateProvider implements McpToolProvider {
        @Override
        public List<McpToolDefinition> getTools(McpCallContext context) {
            return List.of(new McpToolDefinition("enabled_tool", "A clashing tool",
                    Map.of("type", "object", "properties", Map.of())));
        }

        @Override
        public Map<String, Object> executeTool(String name, Map<String, Object> arguments,
                McpCallContext context) {
            return ToolResult.ok("result", "duplicate");
        }
    }
}
