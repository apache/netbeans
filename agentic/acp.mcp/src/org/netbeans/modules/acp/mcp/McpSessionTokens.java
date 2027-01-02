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
package org.netbeans.modules.acp.mcp;

import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.stream.Collectors;
import org.netbeans.modules.acp.mcp.spi.McpCallContext;
import org.netbeans.modules.acp.mcp.spi.McpToolProvider;
import org.netbeans.modules.acp.mcp.spi.McpToolRegistry;

/**
 * The bearer tokens of the MCP sessions and the context of each one: its
 * tools and its folders. Shared by the transports, so that a token works on
 * any of them and one revocation ends it everywhere.
 */
final class McpSessionTokens {

    private static final Logger LOG = Logger.getLogger(McpSessionTokens.class.getName());
    private static final int TOKEN_BYTES = 32;

    private final McpToolRegistry registry;
    private final SecureRandom secureRandom = new SecureRandom();
    private final ConcurrentHashMap<String, McpCallContext> contexts = new ConcurrentHashMap<>();
    private final List<Consumer<String>> revocationListeners = new CopyOnWriteArrayList<>();

    McpSessionTokens(McpToolRegistry registry) {
        this.registry = registry;
    }

    /**
     * Issues a token for the given tools on all open projects.
     *
     * @param enabledTools the tools of the session, or {@code null} for the default tools of the registry
     */
    String create(Set<String> enabledTools) {
        return create(enabledTools, null, List.of());
    }

    /**
     * Issues a token for the given tools, bounded by the session's folders.
     *
     * @param enabledTools  the tools of the session, or {@code null} for the default tools of the registry
     * @param workspace     the session's folder, or {@code null} for all open projects
     * @param allowedWrites further folders the session's tools may change
     */
    String create(Set<String> enabledTools, Path workspace, List<Path> allowedWrites) {
        byte[] tokenBytes = new byte[TOKEN_BYTES];
        secureRandom.nextBytes(tokenBytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(tokenBytes);
        Set<String> tools = enabledTools != null ? enabledTools
                : registry.getAllTools().stream().map(McpToolProvider.McpToolDefinition::name)
                        .collect(Collectors.toUnmodifiableSet());
        contexts.put(token, new McpCallContext(workspace, allowedWrites, tools));
        LOG.log(Level.FINE, "MCP session created in {0}, tools: {1}",
                new Object[]{workspace != null ? workspace : "all open projects",
                    enabledTools != null ? enabledTools : "defaults"});
        return token;
    }

    /** @return the context of a live token, or {@code null} if the token is unknown or revoked */
    McpCallContext contextOf(String token) {
        return token == null ? null : contexts.get(token);
    }

    /**
     * Calls the listener with each token revoked from now on, for a transport
     * to end the token's connections.
     */
    void addRevocationListener(Consumer<String> listener) {
        revocationListeners.add(listener);
    }

    void remove(String token) {
        if (token != null && contexts.remove(token) != null) {
            revoked(token);
        }
    }

    void clear() {
        for (String token : List.copyOf(contexts.keySet())) {
            remove(token);
        }
    }

    private void revoked(String token) {
        for (Consumer<String> listener : revocationListeners) {
            listener.accept(token);
        }
    }
}
