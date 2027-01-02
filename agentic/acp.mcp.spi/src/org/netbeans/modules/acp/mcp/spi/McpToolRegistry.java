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

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;
import javax.swing.event.ChangeListener;
import org.openide.util.ChangeSupport;
import org.openide.util.Lookup;
import org.openide.util.LookupListener;

/**
 * Registry of the MCP tools contributed by the {@link McpToolProvider}
 * implementations registered in the default lookup.
 *
 * <p>Providers are discovered dynamically, so any module registering an
 * {@code McpToolProvider} service contributes its tools — including modules
 * enabled after the IDE has started. The cached view of the tools is
 * invalidated whenever the set of providers changes, and listeners added
 * through {@link #addChangeListener} are notified so they can refresh.
 */
public final class McpToolRegistry {

    private static final Logger LOG = Logger.getLogger(McpToolRegistry.class.getName());
    private static final McpToolRegistry INSTANCE = new McpToolRegistry();

    private final ChangeSupport changeSupport = new ChangeSupport(this);
    private final Lookup.Result<McpToolProvider> providers;
    /**
     * Kept in a field so the listener is not garbage collected: the registry
     * is a singleton living for the whole lifetime of the IDE.
     */
    private final LookupListener providerListener = evt -> providersChanged();

    /** Guards {@link #catalog} and {@link #generation}; never held while a provider runs. */
    private final Object lock = new Object();
    private Catalog catalog;
    /** Counts the invalidations, so that a catalog loaded before one is not kept. */
    private long generation;

    private McpToolRegistry() {
        providers = Lookup.getDefault().lookupResult(McpToolProvider.class);
        providers.addLookupListener(providerListener);
    }

    public static McpToolRegistry getInstance() {
        return INSTANCE;
    }

    /**
     * The tools of the providers that are enabled by default.
     */
    public List<McpToolProvider.McpToolDefinition> getAllTools() {
        return catalog().defaults();
    }

    /**
     * Every registered tool, whether or not its provider is enabled by default.
     */
    public List<McpToolProvider.McpToolDefinition> getAllAvailableTools() {
        return catalog().all();
    }

    /**
     * Drops the cached tools so the next query re-queries the providers.
     * Called automatically when the set of providers changes.
     */
    public void refresh() {
        synchronized (lock) {
            catalog = null;
            generation++;
        }
        changeSupport.fireChange();
    }

    /**
     * Adds a listener notified whenever the set of available tools changes,
     * typically because a module contributing tools was enabled or disabled.
     */
    public void addChangeListener(ChangeListener listener) {
        changeSupport.addChangeListener(listener);
    }

    public void removeChangeListener(ChangeListener listener) {
        changeSupport.removeChangeListener(listener);
    }

    /**
     * The tools offered to a client, as their providers describe them for it:
     * those named by {@link McpCallContext#offeredTools()}, in registry order.
     */
    public List<McpToolProvider.McpToolDefinition> getTools(McpCallContext context) {
        Map<String, McpToolProvider> owners = catalog().owners();
        List<McpToolProvider.McpToolDefinition> tools = new ArrayList<>();
        for (McpToolProvider provider : new LinkedHashSet<>(owners.values())) {
            List<McpToolProvider.McpToolDefinition> described;
            try {
                described = provider.getTools(context);
            } catch (RuntimeException | LinkageError ex) {
                LOG.log(Level.WARNING, "Ignoring the MCP tools of " + provider.getClass().getName(), ex);
                continue;
            }
            for (McpToolProvider.McpToolDefinition tool : described) {
                if (owners.get(tool.name()) == provider && context.offeredTools().contains(tool.name())) {
                    tools.add(tool);
                }
            }
        }
        return Collections.unmodifiableList(tools);
    }

    /**
     * Runs a tool for a client. Whether the client may call it is the caller's
     * decision; the provider keeps the call inside the context's bounds.
     */
    public Map<String, Object> executeTool(String name, Map<String, Object> arguments, McpCallContext context)
            throws Exception {
        McpToolProvider provider = catalog().owners().get(name);
        if (provider == null) {
            throw new IllegalArgumentException("Unknown tool: " + name);
        }
        LOG.log(Level.FINE, "Executing MCP tool: {0}", name);
        Map<String, Object> result = provider.executeTool(name, arguments, context);
        if (ToolResult.isError(result)) {
            LOG.log(Level.INFO, "MCP tool {0} failed: {1}", new Object[]{name, result.get("message")});
        }
        return result;
    }

    public boolean isToolEnabledByDefault(String toolName) {
        return catalog().defaults().stream().anyMatch(tool -> tool.name().equals(toolName));
    }

    /**
     * The tools grouped under a display label derived from each provider,
     * for presenting the available tools to the user.
     */
    public Map<String, List<McpToolProvider.McpToolDefinition>> getToolsByProvider() {
        Catalog catalog = catalog();
        Map<String, List<McpToolProvider.McpToolDefinition>> result = new LinkedHashMap<>();
        for (McpToolProvider.McpToolDefinition tool : catalog.all()) {
            result.computeIfAbsent(providerLabel(catalog.owners().get(tool.name())), label -> new ArrayList<>())
                    .add(tool);
        }
        result.replaceAll((label, tools) -> Collections.unmodifiableList(tools));
        return result;
    }

    private void providersChanged() {
        LOG.log(Level.FINE, "MCP tool providers changed, invalidating the registry");
        refresh();
    }

    /**
     * The current catalog, loaded if needed. The providers are asked without
     * the lock: one that is slow, or calls back into the registry, blocks no
     * other caller. Two callers may then load at once; the first catalog
     * stored wins. A catalog loaded across a {@link #refresh} answers its own
     * caller but is not kept.
     */
    private Catalog catalog() {
        long loading;
        synchronized (lock) {
            if (catalog != null) {
                return catalog;
            }
            loading = generation;
        }
        Catalog loaded = Catalog.load(providers.allInstances());
        synchronized (lock) {
            if (generation != loading) {
                return loaded;
            }
            if (catalog == null) {
                catalog = loaded;
            }
            return catalog;
        }
    }

    /**
     * The tools of the providers at one time, and the provider of each one.
     *
     * @param all      every tool, in provider order
     * @param defaults the tools of the providers enabled by default
     * @param owners   the provider of each tool: the first one to name it
     */
    private record Catalog(List<McpToolProvider.McpToolDefinition> all,
            List<McpToolProvider.McpToolDefinition> defaults, Map<String, McpToolProvider> owners) {

        static Catalog load(Collection<? extends McpToolProvider> providers) {
            Map<String, McpToolProvider> owners = new LinkedHashMap<>();
            List<McpToolProvider.McpToolDefinition> all = new ArrayList<>();
            List<McpToolProvider.McpToolDefinition> defaults = new ArrayList<>();
            for (McpToolProvider provider : providers) {
                List<McpToolProvider.McpToolDefinition> tools;
                boolean enabledByDefault;
                try {
                    tools = provider.getTools(McpCallContext.OPEN_PROJECTS);
                    enabledByDefault = provider.isEnabledByDefault();
                } catch (RuntimeException | LinkageError ex) {
                    // One broken provider must not take the tools of the others with it.
                    LOG.log(Level.WARNING, "Ignoring the MCP tools of " + provider.getClass().getName(), ex);
                    continue;
                }
                int added = 0;
                for (McpToolProvider.McpToolDefinition tool : tools) {
                    McpToolProvider previous = owners.putIfAbsent(tool.name(), provider);
                    if (previous != null) {
                        LOG.log(Level.WARNING, "Ignoring duplicate MCP tool {0} from {1}, already provided by {2}",
                                new Object[]{tool.name(), provider.getClass().getName(), previous.getClass().getName()});
                        continue;
                    }
                    all.add(tool);
                    if (enabledByDefault) {
                        defaults.add(tool);
                    }
                    added++;
                }
                LOG.log(Level.FINE, "Loaded {0} tools from {1}",
                        new Object[]{added, provider.getClass().getSimpleName()});
            }
            LOG.log(Level.INFO, "Loaded {0} MCP tools from {1} providers",
                    new Object[]{all.size(), providers.size()});
            return new Catalog(List.copyOf(all), List.copyOf(defaults), Collections.unmodifiableMap(owners));
        }
    }

    private static String providerLabel(McpToolProvider provider) {
        String name = provider.getClass().getSimpleName();
        if (name.endsWith("ToolProvider")) {
            name = name.substring(0, name.length() - "ToolProvider".length());
        } else if (name.endsWith("Provider")) {
            name = name.substring(0, name.length() - "Provider".length());
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (i > 0 && Character.isUpperCase(c)) {
                sb.append(' ');
            }
            sb.append(c);
        }
        return sb.toString();
    }
}
