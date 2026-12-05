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

package org.netbeans.modules.bld;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import org.json.simple.JSONObject;

/**
 * Tests for {@link BldMcpClient} against {@link FakeMcpServer}: the full
 * handshake and the reading of the model, including the newline framing of
 * the stdio transport (a message that is not terminated with a newline
 * blocks the server's line reader until the timeout expires).
 *
 * @author mbien
 */
public class BldMcpClientTest extends AbstractBldTestCase {

    public BldMcpClientTest(String name) {
        super(name);
    }

    public void testReadModel() throws Exception {
        BldMcpClient.McpRead read = BldMcpClient.readModel(fakeServerCmd(), getWorkDir());
        assertNotNull("read from the fake MCP server", read);
        assertNotNull("model read from the fake MCP server", read.model());
        assertEquals("toy", read.model().get("name")); //NOI18N
        assertEquals("toyapp.Main", read.model().get("mainClass")); //NOI18N
        assertEquals(Boolean.TRUE, read.testTakesOptions());
    }

    public void testReadModelTestTakesNoOptions() throws Exception {
        BldMcpClient.McpRead read = BldMcpClient.readModel(fakeServerCmd("-Dfake.test.takes.options=false"), getWorkDir()); //NOI18N
        assertNotNull(read);
        assertEquals(Boolean.FALSE, read.testTakesOptions());
    }

    public void testTestTakesOptions() {
        assertNull(BldMcpClient.testTakesOptions(null));
        assertNull(BldMcpClient.testTakesOptions(parse(
                """
                {"jsonrpc":"2.0","id":3}
                """)));
        assertNull(BldMcpClient.testTakesOptions(parse(
                """
                {"jsonrpc":"2.0","id":3,"result":{"tools":[]}}
                """)));
        assertTrue(BldMcpClient.testTakesOptions(parse(
                """
                {"jsonrpc":"2.0","id":3,"result":{"tools":[
                  {"name":"test","description":"Tests the project with JUnit (takes options)"}
                ]}}
                """)));
        assertFalse(BldMcpClient.testTakesOptions(parse(
                """
                {"jsonrpc":"2.0","id":3,"result":{"tools":[
                  {"name":"test","description":"Tests the project"}
                ]}}
                """)));
    }

    private static JSONObject parse(String json) {
        return (JSONObject) org.json.simple.JSONValue.parse(json);
    }

    /**
     * Runs the fake MCP server as a separate JVM on the same classpath as
     * this test, standing in for the {@code bld mcp} process.
     */
    private static List<String> fakeServerCmd(String... jvmArgs) {
        List<String> cmd = new ArrayList<>();
        cmd.add(new File(System.getProperty("java.home"), "bin" + File.separator + "java").getAbsolutePath()); //NOI18N
        cmd.add("-cp"); //NOI18N
        cmd.add(System.getProperty("java.class.path")); //NOI18N
        cmd.addAll(List.of(jvmArgs));
        cmd.add(FakeMcpServer.class.getName());
        return cmd;
    }

}
