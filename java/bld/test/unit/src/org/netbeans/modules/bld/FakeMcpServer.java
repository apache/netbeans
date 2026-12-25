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

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;

/**
 * A minimal line-based stand-in for the bld MCP stdio server, used by
 * {@link BldMcpClientTest}. Like the real server, it reads whole lines, so a
 * client that fails to terminate its messages with a newline will block here.
 *
 * @author mbien
 */
final class FakeMcpServer {

    private FakeMcpServer() {
    }

    public static void main(String[] args) throws IOException {
        BufferedReader in = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
        BufferedWriter out = new BufferedWriter(new OutputStreamWriter(System.out, StandardCharsets.UTF_8));
        String line;
        while ((line = in.readLine()) != null) {
            if (line.contains("\"initialize\"")) { //NOI18N
                // like the real server: the whole response is one line
                out.write(
                        """
                        {"jsonrpc":"2.0","id":1,"result":{
                          "protocolVersion":"2025-06-18","capabilities":{},
                          "serverInfo":{"name":"fake","version":"1.0"}}}
                        """.replace("\n", "") + "\n"
                );
            } else if (line.contains("\"resources/read\"")) { //NOI18N
                String model =
                        """
                        {"name":"toy","mainClass":"toyapp.Main"}
                        """;
                out.write("""
                        {"jsonrpc":"2.0","id":2,"result":{"contents":[{
                          "uri":"bld://project","mimeType":"application/json",
                          "text":"%s"}]}}
                        """.formatted(escape(model)).replace("\n", "") + "\n"
                );
            } else if (line.contains("\"tools/list\"")) { //NOI18N
                // mirrors the real server: the JUnit-based test tool mentions
                // JUnit in its description, the plain one (base projects) does not
                String description = Boolean.parseBoolean(System.getProperty("fake.test.takes.options", "true")) //NOI18N
                        ? "Tests the project with JUnit (takes options)"
                        : "Tests the project";
                out.write(
                        """
                        {"jsonrpc":"2.0","id":3,"result":{"tools":[{
                          "name":"test","description":"%s"}]}}
                        """.formatted(escape(description)).replace("\n", "") + "\n"
                );
            }
            out.flush();
        }
    }

    private static String escape(String s) {
        return s.replace("\\", "\\\\").replace("\"", "\\\"");
    }

}
