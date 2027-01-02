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

import java.beans.PropertyChangeListener;
import java.beans.PropertyChangeSupport;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.prefs.BackingStoreException;
import java.util.prefs.Preferences;
import java.util.regex.Pattern;
import org.netbeans.api.keyring.Keyring;
import org.openide.util.NbPreferences;

/**
 * Manages agent configurations (CRUD), persisted via {@link NbPreferences}.
 * Agents are stored as indexed preferences entries and fire
 * {@link java.beans.PropertyChangeEvent}s when the list changes.
 * <p>
 * Obtain the singleton instance via {@link #getDefault()}.
 *
 * @since 1.0
 */
public final class AcpAgentManager {

    private static final Logger LOG = Logger.getLogger(AcpAgentManager.class.getName());
    private static final AcpAgentManager INSTANCE = new AcpAgentManager();

    /** Property name fired when the agent list changes. */
    public static final String PROP_AGENTS = "agents"; // NOI18N

    private static final String PREFIX_AGENT = "agent."; // NOI18N
    private static final String KEY_NAME = ".name"; // NOI18N
    private static final String KEY_TRANSPORT_TYPE = ".transportType"; // NOI18N
    private static final String KEY_COMMAND = ".command"; // NOI18N
    private static final String KEY_URL = ".url"; // NOI18N
    private static final String KEY_WORKING_DIRECTORY = ".workingDirectory"; // NOI18N
    private static final String KEY_ENV_COUNT = ".envCount"; // NOI18N
    private static final String KEY_ENV_KEY = ".envKey."; // NOI18N
    private static final String KEY_ENV_VALUE = ".envValue."; // NOI18N
    private static final String KEY_TOOL_COUNT = ".toolCount"; // NOI18N
    private static final String KEY_TOOL_NAME = ".toolName."; // NOI18N
    private static final String KEY_COMMAND_PREFIX = ".commandPrefix"; // NOI18N
    private static final String KEY_MCP_TRANSPORT = ".mcpTransport"; // NOI18N
    private static final String KEY_AGENT_COUNT = "agentCount"; // NOI18N

    private static final String COMMAND_DELIMITER = "\u001F"; // unit separator // NOI18N
    private static final String KEYRING_SENTINEL = "@@KEYRING@@"; // NOI18N
    /** Words of an environment variable's name that make its value a secret. */
    private static final Set<String> SECRET_WORDS = Set.of("KEY", "KEYS", "PAT", "PASS", "PWD", "AUTH", // NOI18N
            "PIN", "OTP", "COOKIE", "JWT", "BEARER", "DSN"); // NOI18N
    /** Parts of an environment variable's name that make its value a secret, even within a word. */
    private static final Pattern SECRET_PARTS = Pattern.compile(
            "TOKEN|SECRET|PASSWORD|PASSWD|PASSPHRASE|CREDENTIAL|APIKEY|PRIVATEKEY|ACCESSKEY"); // NOI18N
    private static final Pattern NAME_WORDS = Pattern.compile("[^A-Za-z0-9]+|(?<=[a-z0-9])(?=[A-Z])"); // NOI18N

    private final Object lock = new Object();
    private final PropertyChangeSupport changeSupport = new PropertyChangeSupport(this);

    AcpAgentManager() {
    }

    /**
     * Returns the default instance of the agent manager.
     *
     * @return the agent manager singleton
     */
    public static AcpAgentManager getDefault() {
        return INSTANCE;
    }

    /**
     * Returns all configured agents.
     *
     * @return an unmodifiable list of agent descriptors
     */
    public List<AcpAgentDescriptor> getAgents() {
        synchronized (lock) {
            return loadAgents();
        }
    }

    private List<AcpAgentDescriptor> loadAgents() {
        Preferences prefs = getPreferences();
        int count = prefs.getInt(KEY_AGENT_COUNT, 0);
        List<AcpAgentDescriptor> result = new ArrayList<>(count);

        for (int i = 0; i < count; i++) {
            AcpAgentDescriptor agent = loadAgent(prefs, i);
            if (agent != null) {
                result.add(agent);
            }
        }
        return Collections.unmodifiableList(result);
    }

    /**
     * Adds a new agent configuration. If an agent with the same name
     * already exists, this method does nothing.
     *
     * @param agent the agent descriptor to add
     */
    public void addAgent(AcpAgentDescriptor agent) {
        Objects.requireNonNull(agent, "agent must not be null");

        List<AcpAgentDescriptor> oldAgents;
        List<AcpAgentDescriptor> newAgents;
        synchronized (lock) {
            oldAgents = loadAgents();
            for (AcpAgentDescriptor existing : oldAgents) {
                if (existing.getName().equals(agent.getName())) {
                    LOG.log(Level.FINE, "Agent already exists: {0}", agent.getName());
                    return;
                }
            }

            newAgents = new ArrayList<>(oldAgents);
            newAgents.add(agent);
            saveAllAgents(newAgents);
        }

        changeSupport.firePropertyChange(PROP_AGENTS, oldAgents, Collections.unmodifiableList(newAgents));
    }

    /**
     * Removes the agent configuration with the given name.
     *
     * @param name the name of the agent to remove
     */
    public void removeAgent(String name) {
        Objects.requireNonNull(name, "name must not be null");

        List<AcpAgentDescriptor> oldAgents;
        List<AcpAgentDescriptor> newAgents = new ArrayList<>();
        boolean found = false;
        synchronized (lock) {
            oldAgents = loadAgents();
            for (AcpAgentDescriptor agent : oldAgents) {
                if (agent.getName().equals(name)) {
                    found = true;
                } else {
                    newAgents.add(agent);
                }
            }
            if (found) {
                saveAllAgents(newAgents);
            }
        }

        if (found) {
            changeSupport.firePropertyChange(PROP_AGENTS, oldAgents, Collections.unmodifiableList(newAgents));
        }
    }

    /**
     * Updates an existing agent configuration. The agent is identified by
     * its name. If no agent with the given name exists, the agent is added.
     *
     * @param agent the updated agent descriptor
     */
    public void updateAgent(AcpAgentDescriptor agent) {
        Objects.requireNonNull(agent, "agent must not be null");

        List<AcpAgentDescriptor> oldAgents;
        List<AcpAgentDescriptor> newAgents = new ArrayList<>();
        synchronized (lock) {
            oldAgents = loadAgents();
            boolean found = false;
            for (AcpAgentDescriptor existing : oldAgents) {
                if (existing.getName().equals(agent.getName())) {
                    newAgents.add(agent);
                    found = true;
                } else {
                    newAgents.add(existing);
                }
            }

            if (!found) {
                newAgents.add(agent);
            }

            saveAllAgents(newAgents);
        }
        changeSupport.firePropertyChange(PROP_AGENTS, oldAgents, Collections.unmodifiableList(newAgents));
    }

    /**
     * Replaces the entire agent list atomically. More efficient than
     * calling {@link #addAgent}, {@link #removeAgent} and
     * {@link #updateAgent} individually when multiple changes must be
     * persisted, because it writes to preferences and Keyring only once.
     *
     * @param agents the new list of agent descriptors
     */
    public void setAgents(List<AcpAgentDescriptor> agents) {
        Objects.requireNonNull(agents, "agents must not be null");

        List<AcpAgentDescriptor> oldAgents;
        List<AcpAgentDescriptor> newAgents;
        synchronized (lock) {
            oldAgents = loadAgents();
            newAgents = List.copyOf(agents);
            saveAllAgents(new ArrayList<>(agents));
        }
        changeSupport.firePropertyChange(PROP_AGENTS, oldAgents, newAgents);
    }

    /**
     * Adds a property change listener.
     *
     * @param listener the listener to add
     */
    public void addPropertyChangeListener(PropertyChangeListener listener) {
        changeSupport.addPropertyChangeListener(listener);
    }

    /**
     * Removes a property change listener.
     *
     * @param listener the listener to remove
     */
    public void removePropertyChangeListener(PropertyChangeListener listener) {
        changeSupport.removePropertyChangeListener(listener);
    }

    private AcpAgentDescriptor loadAgent(Preferences prefs, int index) {
        String prefix = PREFIX_AGENT + index;
        String name = prefs.get(prefix + KEY_NAME, null);
        if (name == null) {
            return null;
        }

        String transportStr = prefs.get(prefix + KEY_TRANSPORT_TYPE, AcpAgentDescriptor.TransportType.STDIO.name());
        AcpAgentDescriptor.TransportType transportType;
        try {
            transportType = AcpAgentDescriptor.TransportType.valueOf(transportStr);
        } catch (IllegalArgumentException ex) {
            LOG.log(Level.WARNING, "Unknown transport type: {0}, defaulting to STDIO", transportStr);
            transportType = AcpAgentDescriptor.TransportType.STDIO;
        }

        AcpAgentDescriptor.Builder builder = new AcpAgentDescriptor.Builder(name, transportType);

        String commandStr = prefs.get(prefix + KEY_COMMAND, null);
        if (commandStr != null && !commandStr.isEmpty()) {
            builder.command(Arrays.asList(commandStr.split(Pattern.quote(COMMAND_DELIMITER))));
        }

        String url = prefs.get(prefix + KEY_URL, null);
        builder.url(url);

        String workingDir = prefs.get(prefix + KEY_WORKING_DIRECTORY, null);
        builder.workingDirectory(workingDir);

        int envCount = prefs.getInt(prefix + KEY_ENV_COUNT, 0);
        if (envCount > 0) {
            Map<String, String> envVars = new LinkedHashMap<>();
            for (int j = 0; j < envCount; j++) {
                String key = prefs.get(prefix + KEY_ENV_KEY + j, null);
                String value = prefs.get(prefix + KEY_ENV_VALUE + j, ""); // NOI18N
                if (key != null) {
                    if (KEYRING_SENTINEL.equals(value)) {
                        char[] secret = Keyring.read(keyringKey(name, key));
                        if (secret != null) {
                            value = new String(secret);
                            Arrays.fill(secret, '\0');
                        } else {
                            LOG.log(Level.WARNING, "Keyring entry missing for {0},"
                                    + " agent may fail to authenticate", key);
                            value = "";
                        }
                    }
                    envVars.put(key, value);
                }
            }
            builder.environmentVariables(envVars);
        }

        int toolCount = prefs.getInt(prefix + KEY_TOOL_COUNT, -1);
        if (toolCount >= 0) {
            Set<String> enabledTools = new LinkedHashSet<>();
            for (int j = 0; j < toolCount; j++) {
                String toolName = prefs.get(prefix + KEY_TOOL_NAME + j, null);
                if (toolName != null) {
                    enabledTools.add(toolName);
                }
            }
            builder.enabledTools(enabledTools);
        }

        String cmdPrefix = prefs.get(prefix + KEY_COMMAND_PREFIX, null);
        if (cmdPrefix != null) {
            builder.commandPrefix(cmdPrefix);
        }

        String mcpTransport = prefs.get(prefix + KEY_MCP_TRANSPORT, null);
        if (mcpTransport != null) {
            try {
                builder.mcpTransport(AcpAgentDescriptor.McpTransport.valueOf(mcpTransport));
            } catch (IllegalArgumentException ex) {
                LOG.log(Level.WARNING, "Unknown MCP transport: {0}, defaulting to AUTO", mcpTransport);
            }
        }

        try {
            return builder.build();
        } catch (IllegalStateException ex) {
            LOG.log(Level.WARNING, "Invalid agent configuration at index {0}: {1}", new Object[]{index, ex.getMessage()});
            return null;
        }
    }

    /**
     * Saves the agents: their secrets in the keyring, the rest in the
     * preferences. The secrets of former agents and variables are removed
     * last, once the new configuration is stored, so that a failure leaves
     * the former one whole.
     */
    private void saveAllAgents(List<AcpAgentDescriptor> agents) {
        Preferences prefs = getPreferences();

        Set<String> formerSecrets = new LinkedHashSet<>();
        int oldCount = prefs.getInt(KEY_AGENT_COUNT, 0);
        for (int i = 0; i < oldCount; i++) {
            String oldName = prefs.get(PREFIX_AGENT + i + KEY_NAME, null);
            if (oldName == null) {
                continue;
            }
            int oldEnvCount = prefs.getInt(PREFIX_AGENT + i + KEY_ENV_COUNT, 0);
            for (int j = 0; j < oldEnvCount; j++) {
                String oldEnvKey = prefs.get(PREFIX_AGENT + i + KEY_ENV_KEY + j, null);
                if (oldEnvKey != null && KEYRING_SENTINEL.equals(prefs.get(PREFIX_AGENT + i + KEY_ENV_VALUE + j, null))) {
                    formerSecrets.add(keyringKey(oldName, oldEnvKey));
                }
            }
        }

        Map<String, String> entries = new LinkedHashMap<>();
        entries.put(KEY_AGENT_COUNT, Integer.toString(agents.size()));
        for (int i = 0; i < agents.size(); i++) {
            collectAgentEntries(entries, i, agents.get(i));
        }

        // Write new data first, then drop orphans, so a failure never leaves the store emptied
        for (Map.Entry<String, String> e : entries.entrySet()) {
            if (e.getKey().equals(KEY_AGENT_COUNT) || e.getKey().endsWith(KEY_ENV_COUNT)) {
                prefs.putInt(e.getKey(), Integer.parseInt(e.getValue()));
            } else {
                prefs.put(e.getKey(), e.getValue());
            }
        }

        try {
            for (String key : prefs.keys()) {
                if ((key.startsWith(PREFIX_AGENT) || key.equals(KEY_AGENT_COUNT)) && !entries.containsKey(key)) {
                    prefs.remove(key);
                }
            }
        } catch (BackingStoreException ex) {
            LOG.log(Level.WARNING, "Error removing stale agent preferences", ex);
        }

        try {
            prefs.flush();
        } catch (BackingStoreException ex) {
            LOG.log(Level.SEVERE, "Failed to persist agent configurations", ex);
            return; // the former secrets may still be needed
        }
        for (AcpAgentDescriptor agent : agents) {
            for (String key : agent.getEnvironmentVariables().keySet()) {
                if (isSecret(key)) {
                    formerSecrets.remove(keyringKey(agent.getName(), key));
                }
            }
        }
        formerSecrets.forEach(Keyring::delete);
    }

    private void collectAgentEntries(Map<String, String> entries, int index, AcpAgentDescriptor agent) {
        String prefix = PREFIX_AGENT + index;

        entries.put(prefix + KEY_NAME, agent.getName());
        entries.put(prefix + KEY_TRANSPORT_TYPE, agent.getTransportType().name());

        if (!agent.getCommand().isEmpty()) {
            entries.put(prefix + KEY_COMMAND, String.join(COMMAND_DELIMITER, agent.getCommand()));
        }
        if (agent.getUrl() != null) {
            entries.put(prefix + KEY_URL, agent.getUrl());
        }
        if (agent.getWorkingDirectory() != null) {
            entries.put(prefix + KEY_WORKING_DIRECTORY, agent.getWorkingDirectory());
        }

        Map<String, String> envVars = agent.getEnvironmentVariables();
        entries.put(prefix + KEY_ENV_COUNT, Integer.toString(envVars.size()));
        int j = 0;
        for (Map.Entry<String, String> entry : envVars.entrySet()) {
            entries.put(prefix + KEY_ENV_KEY + j, entry.getKey());
            if (isSecret(entry.getKey())) {
                Keyring.save(keyringKey(agent.getName(), entry.getKey()),
                        entry.getValue().toCharArray(),
                        "ACP agent env var: " + entry.getKey()); // NOI18N
                entries.put(prefix + KEY_ENV_VALUE + j, KEYRING_SENTINEL);
            } else {
                entries.put(prefix + KEY_ENV_VALUE + j, entry.getValue());
            }
            j++;
        }

        Set<String> enabledTools = agent.getEnabledTools();
        if (enabledTools != null) {
            entries.put(prefix + KEY_TOOL_COUNT, Integer.toString(enabledTools.size()));
            int t = 0;
            for (String toolName : enabledTools) {
                entries.put(prefix + KEY_TOOL_NAME + t, toolName);
                t++;
            }
        }

        String cmdPrefix = agent.getCommandPrefix();
        if (!AcpAgentDescriptor.DEFAULT_COMMAND_PREFIX.equals(cmdPrefix)) {
            entries.put(prefix + KEY_COMMAND_PREFIX, cmdPrefix);
        }
        if (agent.getMcpTransport() != AcpAgentDescriptor.McpTransport.AUTO) {
            entries.put(prefix + KEY_MCP_TRANSPORT, agent.getMcpTransport().name());
        }
    }

    /**
     * Whether the value of an environment variable is a secret, kept in the
     * keyring rather than in the preferences: {@code PASSWORD}, {@code TOKEN},
     * {@code GITHUB_PAT}, {@code OPENAI_API_KEY}, {@code apiKey}... A name in
     * doubt counts as a secret: the keyring keeps any value.
     */
    static boolean isSecret(String name) {
        if (SECRET_PARTS.matcher(name.toUpperCase(Locale.ROOT)).find()) {
            return true;
        }
        for (String word : NAME_WORDS.split(name)) {
            if (SECRET_WORDS.contains(word.toUpperCase(Locale.ROOT))) {
                return true;
            }
        }
        return false;
    }

    // Name-based (not index-based) so keys remain stable when agents are reordered.
    // Uses COMMAND_DELIMITER to avoid ambiguity when names contain dots.
    private static String keyringKey(String agentName, String envKey) {
        return "acp.agent" + COMMAND_DELIMITER + agentName // NOI18N
                + COMMAND_DELIMITER + envKey; // NOI18N
    }

    private Preferences getPreferences() {
        return NbPreferences.forModule(AcpAgentManager.class);
    }
}
