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
package org.netbeans.modules.acp.api;

import com.agentclientprotocol.sdk.spec.AcpSchema;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.netbeans.modules.acp.spi.AcpMcpServerProvider;
import org.openide.util.Lookup;

/**
 * The bearer tokens of the MCP servers a connection offers, and who owns them:
 * a session being set up, then the session itself. A token is revoked once its
 * last owner lets it go, as one token may serve several sessions.
 * <p>
 * Not thread-safe: the connection calls it under its session lock, so that a
 * token cannot gain an owner while it is being revoked.
 */
final class AcpMcpTokens {

    private static final Logger LOG = Logger.getLogger(AcpMcpTokens.class.getName());
    private static final String BEARER_PREFIX = "Bearer "; // NOI18N
    private static final String AUTHORIZATION_HEADER = "Authorization"; // NOI18N

    private final Map<Object, Set<String>> byOwner = new HashMap<>();
    private final Consumer<String> revoker;

    /** Revokes with every {@link AcpMcpServerProvider} of the default Lookup. */
    AcpMcpTokens() {
        this(AcpMcpTokens::revokeEverywhere);
    }

    AcpMcpTokens(Consumer<String> revoker) {
        this.revoker = Objects.requireNonNull(revoker);
    }

    /**
     * Gives the owner the tokens of the servers it uses, in place of those it
     * had. The tokens of the servers it was given but does not use are revoked,
     * unless another owner has them.
     */
    void own(Object owner, List<AcpSchema.McpServer> used, List<AcpSchema.McpServer> given) {
        revokeUnused(byOwner.put(owner, bearerTokens(used)));
        revokeUnused(bearerTokens(given));
    }

    /** Revokes the tokens of servers no one will use, unless another owner has them. */
    void discard(List<AcpSchema.McpServer> given) {
        revokeUnused(bearerTokens(given));
    }

    /** Hands the tokens of one owner to another, in place of those it had. */
    void transfer(Object from, Object to) {
        Set<String> moved = byOwner.remove(from);
        revokeUnused(moved == null ? byOwner.remove(to) : byOwner.put(to, moved));
    }

    /** Takes the owner's tokens away, revoking those no one else has. */
    void release(Object owner) {
        revokeUnused(byOwner.remove(owner));
    }

    /** Revokes every token. */
    void releaseAll() {
        Set<String> tokens = new LinkedHashSet<>();
        byOwner.values().forEach(tokens::addAll);
        byOwner.clear();
        revokeUnused(tokens);
    }

    /**
     * The bearer tokens of the servers: those of their {@code Authorization}
     * headers, and for stdio those of {@link AcpMcpServerProvider#STDIO_BEARER_TOKEN_ENV}.
     */
    static Set<String> bearerTokens(List<AcpSchema.McpServer> servers) {
        Set<String> tokens = new LinkedHashSet<>();
        for (AcpSchema.McpServer server : servers) {
            List<AcpSchema.HttpHeader> headers;
            if (server instanceof AcpSchema.McpServerHttp http) {
                headers = http.headers();
            } else if (server instanceof AcpSchema.McpServerSse sse) {
                headers = sse.headers();
            } else {
                if (server instanceof AcpSchema.McpServerStdio stdio && stdio.env() != null) {
                    for (AcpSchema.EnvVariable variable : stdio.env()) {
                        if (AcpMcpServerProvider.STDIO_BEARER_TOKEN_ENV.equals(variable.name())
                                && variable.value() != null) {
                            tokens.add(variable.value());
                        }
                    }
                }
                continue;
            }
            if (headers == null) {
                continue;
            }
            for (AcpSchema.HttpHeader header : headers) {
                if (AUTHORIZATION_HEADER.equalsIgnoreCase(header.name())
                        && header.value() != null
                        && header.value().startsWith(BEARER_PREFIX)) {
                    tokens.add(header.value().substring(BEARER_PREFIX.length()));
                }
            }
        }
        return tokens;
    }

    private void revokeUnused(Set<String> tokens) {
        if (tokens == null) {
            return;
        }
        for (String token : tokens) {
            if (byOwner.values().stream().noneMatch(owned -> owned.contains(token))) {
                revoker.accept(token);
            }
        }
    }

    private static void revokeEverywhere(String token) {
        for (AcpMcpServerProvider provider : Lookup.getDefault().lookupAll(AcpMcpServerProvider.class)) {
            try {
                provider.releaseBearerToken(token);
            } catch (Exception ex) {
                LOG.log(Level.WARNING, "Failed to revoke bearer token", ex); // NOI18N
            }
        }
    }
}
