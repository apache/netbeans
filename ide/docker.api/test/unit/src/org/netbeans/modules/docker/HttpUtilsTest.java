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
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import org.netbeans.junit.NbTestCase;

public class HttpUtilsTest extends NbTestCase {

    private static final String NEXT_RESPONSE = "HTTP/1.1 200 OK\r\n"; // NOI18N

    public HttpUtilsTest(String name) {
        super(name);
    }

    public void testReadContentWithLengthStopsAtEndOfBody() throws Exception {
        InputStream is = stream("HTTP/1.1 404 Not Found\r\n"
                + "Content-Type: application/json\r\n"
                + "Content-Length: 22\r\n\r\n"
                + "{\"message\":\"missing\"}\n"
                + NEXT_RESPONSE);
        HttpUtils.Response response = HttpUtils.readResponse(is);

        assertEquals("{\"message\":\"missing\"}\n", HttpUtils.readContent(is, response));
        // the next message on the persistent connection is left untouched
        assertEquals(NEXT_RESPONSE.trim(), HttpUtils.readResponseLine(is));
    }

    public void testReadContentWithTruncatedBody() throws Exception {
        InputStream is = stream("HTTP/1.1 500 Server Error\r\n"
                + "Content-Length: 10\r\n\r\n"
                + "short");
        HttpUtils.Response response = HttpUtils.readResponse(is);
        try {
            HttpUtils.readContent(is, response);
            fail("Truncated body must be reported");
        } catch (IOException ex) {
            // expected
        }
    }

    public void testReadContentChunkedStopsAtEndOfBody() throws Exception {
        InputStream is = stream("HTTP/1.1 409 Conflict\r\n"
                + "Transfer-Encoding: chunked\r\n\r\n"
                + "5\r\nhello\r\n"
                + "6\r\n world\r\n"
                + "0\r\n\r\n"
                + NEXT_RESPONSE);
        HttpUtils.Response response = HttpUtils.readResponse(is);

        assertEquals("hello world", HttpUtils.readContent(is, response));
        assertEquals(NEXT_RESPONSE.trim(), HttpUtils.readResponseLine(is));
    }

    public void testReadContentFromChunkedResponseStream() throws Exception {
        InputStream is = stream("HTTP/1.1 201 Created\r\n"
                + "Transfer-Encoding: chunked\r\n\r\n"
                + "b\r\n{\"Id\":\"42\"}\r\n"
                + "0\r\n\r\n");
        HttpUtils.Response response = HttpUtils.readResponse(is);
        InputStream body = HttpUtils.getResponseStream(is, response, false);

        assertEquals("{\"Id\":\"42\"}", HttpUtils.readContent(body, response));
    }

    public void testReadContentWithoutFramingReadsUntilClose() throws Exception {
        InputStream is = stream("HTTP/1.1 500 Server Error\r\n"
                + "Connection: close\r\n\r\n"
                + "server failure");
        HttpUtils.Response response = HttpUtils.readResponse(is);

        assertEquals("server failure", HttpUtils.readContent(is, response));
    }

    public void testReadContentWithoutBody() throws Exception {
        assertNull(readContentOf("HTTP/1.1 400 Bad Request\r\nContent-Length: 0\r\n\r\n" + NEXT_RESPONSE));
        // no body by definition, even without framing headers
        assertNull(readContentOf("HTTP/1.1 204 No Content\r\n\r\n" + NEXT_RESPONSE));
        assertNull(readContentOf("HTTP/1.1 304 Not Modified\r\n\r\n" + NEXT_RESPONSE));
    }

    private static String readContentOf(String data) throws IOException {
        InputStream is = stream(data);
        HttpUtils.Response response = HttpUtils.readResponse(is);
        String content = HttpUtils.readContent(is, response);
        assertEquals(NEXT_RESPONSE.trim(), HttpUtils.readResponseLine(is));
        return content;
    }

    private static InputStream stream(String data) {
        return new ByteArrayInputStream(data.getBytes(StandardCharsets.ISO_8859_1));
    }
}
