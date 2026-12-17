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
package org.netbeans.modules.docker.api;

import org.json.simple.JSONObject;
import org.json.simple.parser.JSONParser;
import org.netbeans.junit.NbTestCase;

/**
 * Parsing of the events the daemon reports on <code>GET /events</code>, in the
 * current format (API 1.52+ only sends <code>Type</code>, <code>Action</code>
 * and <code>Actor</code>) and in the legacy one (<code>status</code>,
 * <code>id</code> and <code>from</code>).
 */
public class DockerEventParseTest extends NbTestCase {

    private DockerInstance instance;

    public DockerEventParseTest(String name) {
        super(name);
    }

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        instance = DockerInstance.getInstance("http://localhost:1", "test", null, null, null); // NOI18N
    }

    public void testModernImagePull() throws Exception {
        DockerEvent event = parse("{\"Type\":\"image\",\"Action\":\"pull\","
                + "\"Actor\":{\"ID\":\"hello-world:latest\",\"Attributes\":{\"name\":\"hello-world\"}},"
                + "\"scope\":\"local\",\"time\":1733330000,\"timeNano\":1733330000000000000}");
        assertNotNull(event);
        assertEquals(DockerEvent.Status.PULL, event.getStatus());
        assertFalse(event.getStatus().isContainer());
        assertEquals("hello-world:latest", event.getId());
        assertEquals(1733330000L, event.getTime());
    }

    public void testModernContainerCreate() throws Exception {
        DockerEvent event = parse("{\"Type\":\"container\",\"Action\":\"create\","
                + "\"Actor\":{\"ID\":\"0123456789ab\",\"Attributes\":{\"image\":\"alpine:latest\",\"name\":\"test\"}},"
                + "\"scope\":\"local\",\"time\":1733330001,\"timeNano\":1733330001000000000}");
        assertNotNull(event);
        assertEquals(DockerEvent.Status.CREATE, event.getStatus());
        assertTrue(event.getStatus().isContainer());
        assertEquals("0123456789ab", event.getId());
        assertEquals("alpine:latest", event.getFrom());
    }

    public void testActionWithDetails() throws Exception {
        DockerEvent event = parse("{\"Type\":\"container\",\"Action\":\"exec_create: sh -c ls\","
                + "\"Actor\":{\"ID\":\"0123456789ab\",\"Attributes\":{}},\"time\":1733330002}");
        assertNotNull(event);
        assertEquals(DockerEvent.Status.EXEC_CREATE, event.getStatus());

        assertNull(parse("{\"Type\":\"container\",\"Action\":\"health_status: healthy\","
                + "\"Actor\":{\"ID\":\"0123456789ab\",\"Attributes\":{}},\"time\":1733330003}"));
    }

    public void testIrrelevantType() throws Exception {
        // "create" is a known action, but of a network
        assertNull(parse("{\"Type\":\"network\",\"Action\":\"create\","
                + "\"Actor\":{\"ID\":\"abc\",\"Attributes\":{\"name\":\"net\"}},\"time\":1733330004}"));
    }

    public void testLegacyFormat() throws Exception {
        DockerEvent event = parse("{\"status\":\"create\",\"id\":\"0123456789ab\",\"from\":\"alpine:latest\","
                + "\"time\":1733330005}");
        assertNotNull(event);
        assertEquals(DockerEvent.Status.CREATE, event.getStatus());
        assertEquals("0123456789ab", event.getId());
        assertEquals("alpine:latest", event.getFrom());
        assertEquals(1733330005L, event.getTime());
    }

    public void testBothFormats() throws Exception {
        // API 1.22 - 1.51 send both
        DockerEvent event = parse("{\"status\":\"pull\",\"id\":\"alpine:latest\","
                + "\"Type\":\"image\",\"Action\":\"pull\","
                + "\"Actor\":{\"ID\":\"alpine:latest\",\"Attributes\":{\"name\":\"alpine\"}},"
                + "\"time\":1733330006}");
        assertNotNull(event);
        assertEquals(DockerEvent.Status.PULL, event.getStatus());
        assertEquals("alpine:latest", event.getId());
    }

    public void testMissingTime() throws Exception {
        assertNull(parse("{\"Type\":\"image\",\"Action\":\"pull\",\"Actor\":{\"ID\":\"alpine:latest\"}}"));
    }

    private DockerEvent parse(String json) throws Exception {
        return DockerAction.parseEvent(instance, (JSONObject) new JSONParser().parse(json));
    }
}
