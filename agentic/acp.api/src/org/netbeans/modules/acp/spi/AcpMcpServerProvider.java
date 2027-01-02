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
package org.netbeans.modules.acp.spi;

import com.agentclientprotocol.sdk.spec.AcpSchema;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import org.netbeans.modules.acp.api.AcpAgentDescriptor.McpTransport;

/**
 * SPI for providing MCP servers to ACP sessions. Implementations
 * registered in the default Lookup are automatically discovered
 * when creating new ACP sessions.
 * Providers that start an HTTP server must bind it to a single address of
 * the machine: 127.0.0.1, unless the user chose another one. They must never
 * bind it to a wildcard address, such as 0.0.0.0 or ::, which listens on
 * every network at once. They must protect it with unpredictable, revocable
 * bearer tokens, and implement {@link #releaseBearerToken} to revoke tokens
 * they issue.
 * A provider that offers a stdio server backed by such a token passes the
 * token in the environment variable {@link #STDIO_BEARER_TOKEN_ENV}, so
 * that the connection can revoke it like the token of an HTTP server.
 */
public interface AcpMcpServerProvider {

    /**
     * Environment variable of a {@link AcpSchema.McpServerStdio} that carries
     * a bearer token issued by the provider.
     */
    String STDIO_BEARER_TOKEN_ENV = "NETBEANS_MCP_TOKEN"; // NOI18N

    /**
     * Creates the servers for a session. A provider whose tools act on files
     * keeps them inside the session's folders.
     *
     * @param session what the session asks for
     * @return the servers, never {@code null}
     */
    List<AcpSchema.McpServer> getMcpServers(McpSession session);

    /**
     * Revokes a bearer token that was previously issued by this provider.
     * Called when the token is no longer needed, including after a failed
     * session request, session deletion or connection close.
     * <p>
     * The default implementation is a no-op; providers that issue tokens (e.g.
     * the MCP HTTP server) must override this to perform the actual revocation.
     *
     * @param bearerToken the raw token value (without the {@code Bearer } prefix)
     */
    default void releaseBearerToken(String bearerToken) {
    }

    /**
     * Returns a human-readable summary of the tools provided by this
     * MCP server. Each entry is a pair of [name, description].
     * Used by the UI to display available tools after session creation.
     */
    default List<ToolInfo> getAvailableTools() {
        return List.of();
    }

    record ToolInfo(String name, String description) {
    }

    /**
     * What a session asks of the MCP servers.
     *
     * @param enabledTools          the tools of the session, or {@code null} for defaults
     * @param workingDirectory      the session's folder, absolute: the tools' workspace
     * @param additionalDirectories further folders of the session, which its
     *                              tools may change as well; empty for none
     * @param transport             {@link McpTransport#HTTP} or {@link McpTransport#STDIO},
     *                              already resolved from {@link McpTransport#AUTO}.
     *                              Providers that can offer their tools in more
     *                              than one way honour it; the others ignore it.
     */
    record McpSession(Set<String> enabledTools, Path workingDirectory, List<Path> additionalDirectories,
            McpTransport transport) {

        public McpSession {
            enabledTools = enabledTools == null ? null : Set.copyOf(enabledTools);
            Objects.requireNonNull(workingDirectory, "workingDirectory"); // NOI18N
            additionalDirectories = List.copyOf(additionalDirectories);
            Objects.requireNonNull(transport, "transport"); // NOI18N
            if (transport == McpTransport.AUTO) {
                throw new IllegalArgumentException("transport must be resolved"); // NOI18N
            }
        }
    }
}
