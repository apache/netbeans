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

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.Socket;
import java.net.SocketException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.netbeans.junit.NbTestCase;
import org.netbeans.modules.acp.mcp.spi.McpToolRegistry;

/**
 * Slow clients against the request timeout. A class of its own: the JDK reads
 * the timeout once, when its first server is created, and each test class
 * runs in a JVM of its own.
 */
public class McpHttpServerTimeoutTest extends NbTestCase {

    static {
        // Set by the user: the server keeps it. One second, to keep the test short.
        System.setProperty(McpHttpServer.MAX_REQUEST_TIME_PROPERTY, "1"); // NOI18N
    }

    private McpHttpServer server;

    public McpHttpServerTimeoutTest(String name) {
        super(name);
    }

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        McpToolRegistry registry = McpToolRegistry.getInstance();
        server = new McpHttpServer(new McpSessionTokens(registry), new McpMessageHandler(registry));
        server.start();
    }

    @Override
    protected void tearDown() throws Exception {
        try {
            server.stop();
        } finally {
            super.tearDown();
        }
    }

    public void testUserValueIsKept() {
        assertEquals("1", System.getProperty(McpHttpServer.MAX_REQUEST_TIME_PROPERTY));
    }

    /**
     * More slow clients than worker threads: they are cut off, and the server
     * serves others again. Without the timeout, the slow clients would hold
     * the worker threads forever.
     */
    public void testSlowClientsDoNotBlockTheServer() throws Exception {
        List<Socket> slow = new ArrayList<>();
        try {
            for (int i = 0; i < 8; i++) {
                Socket socket = new Socket("127.0.0.1", server.getPort());
                socket.setSoTimeout(10_000);
                // Starts a request that never ends: a worker thread waits for the rest.
                socket.getOutputStream().write(("POST " + McpHttpEndpoint.DEFAULT_PATH + " HTTP/1.1\r\nHost: 127.0.0.1")
                        .getBytes(StandardCharsets.US_ASCII));
                socket.getOutputStream().flush();
                slow.add(socket);
            }
            for (Socket socket : slow) {
                try {
                    assertEquals("The slow client was cut off", -1, socket.getInputStream().read());
                } catch (SocketException reset) {
                    // Cut off as well.
                }
            }
            String response = request();
            assertTrue(response, response.startsWith("HTTP/1.1 401 "));
        } finally {
            for (Socket socket : slow) {
                socket.close();
            }
        }
    }

    /** A request without a token: the server answers it once a worker thread reads it. */
    private String request() throws IOException {
        try (Socket socket = new Socket("127.0.0.1", server.getPort())) {
            socket.setSoTimeout(10_000);
            socket.getOutputStream().write(("POST " + McpHttpEndpoint.DEFAULT_PATH + " HTTP/1.1\r\n"
                    + "Host: 127.0.0.1:" + server.getPort() + "\r\nConnection: close\r\nContent-Length: 0\r\n\r\n")
                    .getBytes(StandardCharsets.US_ASCII));
            socket.getOutputStream().flush();
            ByteArrayOutputStream response = new ByteArrayOutputStream();
            socket.getInputStream().transferTo(response);
            return response.toString(StandardCharsets.US_ASCII);
        }
    }
}
