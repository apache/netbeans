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
package org.netbeans.modules.acp.ui.chat;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;
import java.util.Comparator;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.prefs.BackingStoreException;
import java.util.prefs.Preferences;
import org.openide.util.NbPreferences;

/**
 * Remembers when each agent session was last used from this IDE, for agents
 * that do not report a last-update time when listing sessions.
 */
final class AcpSessionUsage {

    private static final Logger LOG = Logger.getLogger(AcpSessionUsage.class.getName());
    static final int MAX_ENTRIES = 500;

    private final Preferences node;

    AcpSessionUsage(Preferences node) {
        this.node = node;
    }

    static AcpSessionUsage getDefault() {
        return new AcpSessionUsage(NbPreferences.forModule(AcpSessionUsage.class).node("sessionUsage")); // NOI18N
    }

    /** Records that the session was used now. Safe to call from any thread. */
    void recordUse(String agentName, String sessionId) {
        recordUse(agentName, sessionId, Instant.now());
    }

    synchronized void recordUse(String agentName, String sessionId, Instant when) {
        node.putLong(key(agentName, sessionId), when.toEpochMilli());
        prune();
    }

    /** @return the last recorded use, or {@code null} if this IDE never used the session */
    synchronized Instant lastUse(String agentName, String sessionId) {
        long millis = node.getLong(key(agentName, sessionId), -1);
        return millis < 0 ? null : Instant.ofEpochMilli(millis);
    }

    synchronized void forget(String agentName, String sessionId) {
        node.remove(key(agentName, sessionId));
    }

    private void prune() {
        try {
            String[] keys = node.keys();
            if (keys.length <= MAX_ENTRIES) {
                return;
            }
            Arrays.sort(keys, Comparator.comparingLong(k -> node.getLong(k, 0)));
            for (int i = 0; i < keys.length - MAX_ENTRIES; i++) {
                node.remove(keys[i]);
            }
        } catch (BackingStoreException ex) {
            LOG.log(Level.FINE, "Could not prune session usage", ex); // NOI18N
        }
    }

    // Preference keys are limited to 80 characters; session identifiers are not.
    private static String key(String agentName, String sessionId) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256") // NOI18N
                    .digest((agentName + '\0' + sessionId).getBytes(StandardCharsets.UTF_8));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(digest);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }
}
