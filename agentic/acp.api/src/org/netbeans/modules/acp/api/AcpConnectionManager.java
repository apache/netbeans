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

import java.io.IOException;
import java.util.Collection;
import java.util.Collections;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.openide.util.Lookup;
import org.openide.util.lookup.ServiceProvider;

/**
 * Singleton service managing active connections to ACP agents. Provides
 * methods to connect to and disconnect from agents, and to query the
 * set of currently active connections.
 * <p>
 * Obtain the singleton instance via {@link #getDefault()}.
 *
 * @since 1.0
 */
@ServiceProvider(service = AcpConnectionManager.class)
public final class AcpConnectionManager {

    private static final Logger LOG = Logger.getLogger(AcpConnectionManager.class.getName());

    private final Map<String, AcpConnection> connections = new ConcurrentHashMap<>();
    /** One lock per agent name: connecting to one agent waits for no other. */
    private final Map<String, Object> connecting = new ConcurrentHashMap<>();

    /** The instance used when none is registered, as in tests: one, so its connections are shared. */
    private static final class Fallback {
        static final AcpConnectionManager INSTANCE = new AcpConnectionManager();
    }

    /**
     * Returns the default instance of the connection manager.
     *
     * @return the connection manager singleton
     */
    public static AcpConnectionManager getDefault() {
        AcpConnectionManager mgr = Lookup.getDefault().lookup(AcpConnectionManager.class);
        return mgr != null ? mgr : Fallback.INSTANCE;
    }

    /**
     * Creates a new connection to the specified agent and establishes it.
     * If a connection for the same agent name already exists, the existing
     * connection is returned.
     *
     * @param descriptor the agent descriptor
     * @return the established connection
     * @throws IOException if the connection cannot be established
     */
    public AcpConnection connect(AcpAgentDescriptor descriptor) throws IOException {
        Objects.requireNonNull(descriptor, "descriptor must not be null");

        // Connecting starts the agent and waits for it: under a lock of its own name,
        // not within the map, where it would block the agents whose names share a bin.
        String name = descriptor.getName();
        synchronized (connecting.computeIfAbsent(name, key -> new Object())) {
            AcpConnection existing = connections.get(name);
            if (existing != null && existing.isConnected()) {
                return existing;
            }
            if (existing != null) {
                connections.remove(name, existing);
                existing.close();
            }
            AcpConnection created = new AcpConnection(descriptor);
            created.connect();
            connections.put(name, created);
            LOG.log(Level.INFO, "Agent connected: {0}", name);
            return created;
        }
    }

    /**
     * Disconnects from the agent described by the given descriptor. If no
     * active connection exists for the agent, this method does nothing.
     *
     * @param descriptor the agent descriptor
     */
    public void disconnect(AcpAgentDescriptor descriptor) {
        Objects.requireNonNull(descriptor, "descriptor must not be null");

        AcpConnection connection;
        synchronized (connecting.computeIfAbsent(descriptor.getName(), key -> new Object())) {
            connection = connections.remove(descriptor.getName());
        }
        if (connection != null) {
            connection.close();
            LOG.log(Level.INFO, "Agent disconnected: {0}", descriptor.getName());
        }
    }

    /**
     * Returns an unmodifiable collection of all currently active connections.
     *
     * @return active connections, never {@code null}
     */
    public Collection<AcpConnection> getActiveConnections() {
        return Collections.unmodifiableCollection(connections.values());
    }
}
