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

import java.io.IOException;
import java.net.MalformedURLException;
import java.net.URL;
import org.netbeans.junit.NbTestCase;

public class NamedPipeURLConnectionTest extends NbTestCase {

    public NamedPipeURLConnectionTest(String name) {
        super(name);
    }

    public void testPipeNameFromDockerHostFormat() throws Exception {
        assertEquals("\\\\.\\pipe\\docker_engine",
                NamedPipeURLConnection.getPipeName(url("npipe:////./pipe/docker_engine")));
    }

    public void testPipeNameWithServerAsHost() throws Exception {
        assertEquals("\\\\.\\pipe\\docker_engine",
                NamedPipeURLConnection.getPipeName(url("npipe://./pipe/docker_engine")));
        assertEquals("\\\\server\\pipe\\docker_engine",
                NamedPipeURLConnection.getPipeName(url("npipe://server/pipe/docker_engine")));
    }

    public void testInvalidPipeNames() throws Exception {
        assertInvalid("npipe:////./docker_engine");
        assertInvalid("npipe:////./pipe/");
        assertInvalid("npipe:///pipe/docker_engine");
    }

    public void testWrongProtocol() throws Exception {
        try {
            new NamedPipeURLConnection(new URL("http://localhost:2375"));
            fail("Only npipe URLs are accepted");
        } catch (MalformedURLException ex) {
            // expected
        }
    }

    public void testClosedConnectionCannotBeReused() throws Exception {
        NamedPipeURLConnection connection = new NamedPipeURLConnection(url("npipe:////./pipe/docker_engine"));
        connection.close();
        // closing again does nothing
        connection.close();
        try {
            connection.connect();
            fail("A closed connection must not reconnect");
        } catch (IOException ex) {
            // expected
        }
    }

    private static void assertInvalid(String spec) throws Exception {
        try {
            NamedPipeURLConnection.getPipeName(url(spec));
            fail("Invalid named pipe URL accepted: " + spec);
        } catch (MalformedURLException ex) {
            // expected
        }
    }

    private static URL url(String spec) throws MalformedURLException {
        return new URL(null, spec, new NamedPipeURLStreamHandler());
    }
}
