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
package org.netbeans.modules.docker;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import org.netbeans.junit.NbTestCase;

public class HttpUtilsTest extends NbTestCase {

    private static final String CREATED_BODY = "{\"Id\":\"e90e34656806\",\"Warnings\":[]}";

    public HttpUtilsTest(String name) {
        super(name);
    }

    public void testReadContentWithContentLength() throws Exception {
        InputStream is = stream("HTTP/1.1 201 Created\r\n"
                + "Content-Type: application/json\r\n"
                + "Content-Length: " + CREATED_BODY.length() + "\r\n"
                + "\r\n"
                + CREATED_BODY);
        HttpUtils.Response response = HttpUtils.readResponse(is);
        assertEquals(CREATED_BODY, HttpUtils.readContent(is, response));
    }

    public void testReadContentChunkedFromRawStream() throws Exception {
        InputStream is = stream(chunkedResponse("400 Bad Request", "{\"message\":\"invalid ",
                "mount config\"}"));
        HttpUtils.Response response = HttpUtils.readResponse(is);
        assertEquals("{\"message\":\"invalid mount config\"}", HttpUtils.readContent(is, response));
    }

    public void testReadContentChunkedFromResponseStream() throws Exception {
        InputStream is = stream(chunkedResponse("201 Created", CREATED_BODY));
        HttpUtils.Response response = HttpUtils.readResponse(is);
        InputStream body = HttpUtils.getResponseStream(is, response, false);
        assertEquals(CREATED_BODY, HttpUtils.readContent(body, response));
    }

    public void testReadContentChunkedEmpty() throws Exception {
        InputStream is = stream("HTTP/1.1 204 No Content\r\n"
                + "Transfer-Encoding: chunked\r\n"
                + "\r\n"
                + "0\r\n"
                + "\r\n");
        HttpUtils.Response response = HttpUtils.readResponse(is);
        assertNull(HttpUtils.readContent(is, response));
    }

    public void testReadContentChunkedLeavesNextResponse() throws Exception {
        // DockerAction.run() sends the start request on the same connection
        // after reading the create response.
        InputStream is = stream(chunkedResponse("201 Created", CREATED_BODY)
                + "HTTP/1.1 204 No Content\r\n"
                + "\r\n");
        HttpUtils.Response response = HttpUtils.readResponse(is);
        assertEquals(CREATED_BODY, HttpUtils.readContent(is, response));
        assertEquals(204, HttpUtils.readResponse(is).getCode());
    }

    private static String chunkedResponse(String status, String... chunks) {
        StringBuilder sb = new StringBuilder();
        sb.append("HTTP/1.1 ").append(status).append("\r\n");
        sb.append("Content-Type: application/json\r\n");
        sb.append("Transfer-Encoding: chunked\r\n");
        sb.append("\r\n");
        for (String chunk : chunks) {
            sb.append(Integer.toHexString(chunk.getBytes(StandardCharsets.UTF_8).length)).append("\r\n");
            sb.append(chunk).append("\r\n");
        }
        sb.append("0\r\n\r\n");
        return sb.toString();
    }

    private static InputStream stream(String data) {
        return new ByteArrayInputStream(data.getBytes(StandardCharsets.UTF_8));
    }
}
