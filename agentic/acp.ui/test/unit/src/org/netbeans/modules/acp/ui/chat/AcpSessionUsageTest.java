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

import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.prefs.Preferences;
import junit.framework.TestCase;
import org.netbeans.modules.acp.api.AcpSessionInfo;

public class AcpSessionUsageTest extends TestCase {

    private Preferences node;

    @Override
    protected void setUp() throws Exception {
        node = Preferences.userRoot().node("org/netbeans/modules/acp/ui/test/" + getName() + System.nanoTime());
    }

    @Override
    protected void tearDown() throws Exception {
        node.removeNode();
    }

    public void testRecordsLastUsePerAgentAndSession() {
        AcpSessionUsage usage = new AcpSessionUsage(node);
        Instant first = Instant.parse("2026-12-01T10:00:00Z");
        Instant later = Instant.parse("2026-12-02T11:30:00Z");
        usage.recordUse("Copilot", "s1", first);
        usage.recordUse("Copilot", "s1", later);
        usage.recordUse("Bob", "s2", first);
        assertEquals(later, usage.lastUse("Copilot", "s1"));
        assertEquals(first, usage.lastUse("Bob", "s2"));
        assertNull("same id, other agent", usage.lastUse("Bob", "s1"));
        usage.forget("Copilot", "s1");
        assertNull(usage.lastUse("Copilot", "s1"));
    }

    public void testLongSessionIdsFitPreferenceKeys() {
        AcpSessionUsage usage = new AcpSessionUsage(node);
        String id = "x".repeat(500);
        Instant when = Instant.parse("2026-12-03T08:00:00Z");
        usage.recordUse("Copilot", id, when);
        assertEquals(when, usage.lastUse("Copilot", id));
    }

    public void testOldestEntriesArePruned() throws Exception {
        AcpSessionUsage usage = new AcpSessionUsage(node);
        Instant start = Instant.parse("2026-01-01T00:00:00Z");
        for (int i = 0; i <= AcpSessionUsage.MAX_ENTRIES; i++) {
            usage.recordUse("Copilot", "s" + i, start.plusSeconds(i));
        }
        assertEquals(AcpSessionUsage.MAX_ENTRIES, node.keys().length);
        assertNull(usage.lastUse("Copilot", "s0"));
        assertNotNull(usage.lastUse("Copilot", "s" + AcpSessionUsage.MAX_ENTRIES));
    }

    public void testLastUseIsTheLaterOfAgentAndIde() {
        AcpSessionInfo info = new AcpSessionInfo("s1", "Title", "2026-12-01T10:00:00Z");
        Instant recorded = Instant.parse("2026-12-05T09:00:00Z");
        assertEquals(recorded, AcpSessionBrowser.lastUse(info, recorded));
        assertEquals(Instant.parse("2026-12-01T10:00:00Z"),
                AcpSessionBrowser.lastUse(info, Instant.parse("2026-11-01T00:00:00Z")));
        assertEquals(recorded, AcpSessionBrowser.lastUse(new AcpSessionInfo("s2", null, null), recorded));
        assertNull(AcpSessionBrowser.lastUse(new AcpSessionInfo("s3", null, "not a date"), null));
    }

    public void testTimestampsWithAndWithoutZone() {
        assertEquals(Instant.parse("2026-12-07T08:06:28.718Z"),
                AcpSessionBrowser.parseTimestamp("2026-12-07T08:06:28.718Z"));
        assertEquals(Instant.parse("2026-12-07T08:06:28Z"),
                AcpSessionBrowser.parseTimestamp("2026-12-07T09:06:28+01:00"));
        assertEquals(java.time.LocalDateTime.parse("2026-12-07T08:06:28").atZone(ZoneId.systemDefault()).toInstant(),
                AcpSessionBrowser.parseTimestamp("2026-12-07T08:06:28"));
        assertNull(AcpSessionBrowser.parseTimestamp(""));
    }

    public void testSortsMostRecentFirstAndUndatedLast() {
        AcpSessionInfo old = new AcpSessionInfo("old", null, null);
        AcpSessionInfo recent = new AcpSessionInfo("recent", null, null);
        AcpSessionInfo undatedA = new AcpSessionInfo("undatedA", null, null);
        AcpSessionInfo undatedB = new AcpSessionInfo("undatedB", null, null);
        Map<AcpSessionInfo, Instant> lastUse = new java.util.HashMap<>();
        lastUse.put(old, Instant.parse("2026-01-01T00:00:00Z"));
        lastUse.put(recent, Instant.parse("2026-12-01T00:00:00Z"));
        assertEquals(List.of(recent, old, undatedA, undatedB),
                AcpSessionBrowser.sortByLastUse(List.of(undatedA, old, undatedB, recent), lastUse));
    }

    public void testShortTitleKeepsFirstMeaningfulLine() {
        assertEquals("Project Context", AcpSessionBrowser.shortTitle("\n## Project Context\n\n- **Project name**: ACP UI", "id"));
        assertEquals("Fix the build", AcpSessionBrowser.shortTitle("Fix the build", "id"));
        assertEquals("id", AcpSessionBrowser.shortTitle("  \n ", "id"));
        assertEquals("id", AcpSessionBrowser.shortTitle(null, "id"));
        String longTitle = AcpSessionBrowser.shortTitle("a".repeat(300), "id");
        assertEquals(120, longTitle.length());
        assertTrue(longTitle.endsWith("…"));
    }
}
