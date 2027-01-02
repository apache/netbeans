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

import java.net.URI;
import java.util.prefs.Preferences;
import org.netbeans.junit.NbTestCase;
import org.openide.util.NbPreferences;

public class McpHttpEndpointTest extends NbTestCase {

    public McpHttpEndpointTest(String name) {
        super(name);
    }

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        preferences().clear();
    }

    public void testDefaultIsLoopbackOnAnyPort() {
        assertEquals(McpHttpEndpoint.DEFAULT, McpHttpEndpoint.load());
        assertEquals("127.0.0.1", McpHttpEndpoint.DEFAULT.host());
        assertEquals(McpHttpEndpoint.ANY_PORT, McpHttpEndpoint.DEFAULT.port());
        assertEquals("/mcp", McpHttpEndpoint.DEFAULT.path());
        assertEquals("http://127.0.0.1:4321/mcp", McpHttpEndpoint.DEFAULT.url(4321));
        assertEquals("http://127.0.0.1:*/mcp", McpHttpEndpoint.DEFAULT.describe());
        assertEquals("http://[::1]:8080/mcp", new McpHttpEndpoint("::1", 8080, "/mcp").describe());
    }

    public void testNormalization() {
        McpHttpEndpoint endpoint = new McpHttpEndpoint(" [::1] ", 8080, " tools/mcp/ ");
        assertEquals("::1", endpoint.host());
        assertEquals("/tools/mcp", endpoint.path());
        assertEquals("http://[::1]:8080/tools/mcp", endpoint.url(8080));
        assertEquals("/", new McpHttpEndpoint("127.0.0.1", 0, "/").path());
    }

    public void testWildcardHostsAreRefused() throws Exception {
        for (String host : new String[] {"0.0.0.0", "::", "[::]", "0:0:0:0:0:0:0:0", "::ffff:0.0.0.0"}) {
            assertTrue(host, McpHttpEndpoint.isWildcardHost(host));
            assertFalse(host, McpHttpEndpoint.isValidHost(host));
            try {
                new McpHttpEndpoint(host, 0, "/mcp");
                fail("Wildcard accepted: " + host);
            } catch (IllegalArgumentException expected) {
            }
        }
        // Short IPv4 forms would bind every address too: Java reads "0" as 0.0.0.0.
        for (String host : new String[] {"0", "0.0", "0.0.0"}) {
            assertFalse(host, McpHttpEndpoint.isValidHost(host));
        }
        for (String host : new String[] {"127.0.0.1", "192.168.1.5", "::1", "localhost"}) {
            assertFalse(host, McpHttpEndpoint.isWildcardHost(host));
        }
        preferences().put(McpHttpEndpoint.KEY_HOST, "0.0.0.0");
        assertEquals("A stored wildcard falls back to the default", McpHttpEndpoint.DEFAULT, McpHttpEndpoint.load());
        preferences().put(McpHttpEndpoint.KEY_HOST, "localhost");
        assertEquals("A stored name falls back to the default", McpHttpEndpoint.DEFAULT, McpHttpEndpoint.load());
    }

    public void testIpLiteralsAreNeverLookedUp() {
        assertEquals("192.168.1.5", McpHttpEndpoint.ipLiteral("192.168.1.5").getHostAddress());
        assertNotNull(McpHttpEndpoint.ipLiteral("fe80::1"));
        for (String host : new String[] {"localhost", "evil.example", "1.2.3.4.5", "256.1.1.1", "010.0.0.1", "1:2:zz",
                "1:2", null}) {
            assertNull(String.valueOf(host), McpHttpEndpoint.ipLiteral(host));
        }
    }

    public void testLoopbackHosts() {
        for (String host : new String[] {"127.0.0.1", "127.1.2.3", "localhost", "LocalHost", "::1", "[::1]",
                "0:0:0:0:0:0:0:1"}) {
            assertTrue(host, McpHttpEndpoint.isLoopbackHost(host));
        }
        for (String host : new String[] {"127.evil.example", "127.0.0.256", "127.0.0", "10.0.0.1", "0.0.0.0", "::",
                "localhost.evil.example", "", null}) {
            assertFalse(host, McpHttpEndpoint.isLoopbackHost(host));
        }
        assertTrue(McpHttpEndpoint.DEFAULT.isLoopback());
        assertFalse(new McpHttpEndpoint("192.168.1.5", 0, "/mcp").isLoopback());
    }

    public void testValidation() {
        for (String host : new String[] {"", " ", "a b", "-host", "host/", "evil.example:80", "1.2.3.4.5", "256.1.1.1",
                "host-.lan", "a..b", "box.123", "-a.b", "host.", ".host", "a_b",
                // Names, even valid ones: the server would bind one of their addresses only.
                "localhost", "my-box.local", "Box1.example.org", null}) {
            assertFalse(host, McpHttpEndpoint.isValidHost(host));
        }
        for (String host : new String[] {"127.0.0.1", "127.0.0.2", "::1", "[fe80::1]", "192.168.1.5", "10.0.0.1"}) {
            assertTrue(host, McpHttpEndpoint.isValidHost(host));
            // The agents get the URL: java.net.URI must find its host and port.
            URI url = URI.create(new McpHttpEndpoint(host, 0, "/mcp").url(41234));
            assertNotNull(host, url.getHost());
            assertEquals(host, 41234, url.getPort());
        }
        for (String path : new String[] {"/a b", "/mcp?x=1", "/mcp#frag", "/../mcp", "/./mcp", "//mcp", null}) {
            assertFalse(path, McpHttpEndpoint.isValidPath(path));
        }
        assertFalse(McpHttpEndpoint.isValidPort(-1));
        assertFalse(McpHttpEndpoint.isValidPort(65536));
        try {
            new McpHttpEndpoint("127.0.0.1", 70000, "/mcp");
            fail("Invalid port accepted");
        } catch (IllegalArgumentException expected) {
        }
    }

    public void testStoreAndLoad() throws Exception {
        McpHttpEndpoint custom = new McpHttpEndpoint("127.0.0.2", 8765, "/ide");
        custom.store();
        assertEquals(custom, McpHttpEndpoint.load());

        McpHttpEndpoint.DEFAULT.store();
        assertEquals(0, preferences().keys().length);
        assertEquals(McpHttpEndpoint.DEFAULT, McpHttpEndpoint.load());
    }

    public void testInvalidStoredValuesFallBackToDefaults() {
        Preferences prefs = preferences();
        prefs.put(McpHttpEndpoint.KEY_HOST, "not a host");
        prefs.putInt(McpHttpEndpoint.KEY_PORT, 99999);
        prefs.put(McpHttpEndpoint.KEY_PATH, "/bad path");
        assertEquals(McpHttpEndpoint.DEFAULT, McpHttpEndpoint.load());
    }

    private static Preferences preferences() {
        return NbPreferences.forModule(McpHttpEndpoint.class);
    }
}
