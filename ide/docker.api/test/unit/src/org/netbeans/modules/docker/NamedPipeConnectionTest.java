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
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.netbeans.junit.NbTestCase;
import org.openide.util.BaseUtilities;

/**
 * Live integration test against a local Docker Engine named pipe.
 * Skipped by default; enable with {@code -Dtest.docker.npipe=true}.
 *
 * @author matteo
 */
public class NamedPipeConnectionTest extends NbTestCase {

    private static final String DOCKER_ENGINE_PIPE = "docker_engine"; // NOI18N
    private static final String DOCKER_ENGINE_NAMED_PIPE_URL = "npipe:////./pipe/" + DOCKER_ENGINE_PIPE; // NOI18N

    public NamedPipeConnectionTest(String name) {
        super(name);
    }

    @Override
    public boolean canRun() {
        return super.canRun()
                && Boolean.getBoolean("test.docker.npipe") // NOI18N
                && BaseUtilities.isWindows()
                && isPipeAvailable(DOCKER_ENGINE_PIPE);
    }

    public void testPingDockerEngineViaNamedPipe() throws Exception {
        Endpoint endpoint = Endpoint.forNamedPipe(dockerEngineUrl());
        try {
            sendPing(endpoint.getOutputStream());

            InputStream is = endpoint.getInputStream();
            HttpUtils.Response response = HttpUtils.readResponse(is);
            assertEquals("Docker Engine /_ping should return HTTP 200",
                    HttpURLConnection.HTTP_OK, response.getCode());
            assertEquals("OK", HttpUtils.readContent(is, response));
        } finally {
            endpoint.close();
        }
    }

    public void testWriteWhileReadIsPending() throws Exception {
        Endpoint endpoint = Endpoint.forNamedPipe(dockerEngineUrl());
        try {
            InputStream is = endpoint.getInputStream();
            // the read blocks until the response arrives, the write must not wait for it
            CompletableFuture<HttpUtils.Response> response = CompletableFuture.supplyAsync(() -> {
                try {
                    return HttpUtils.readResponse(is);
                } catch (IOException ex) {
                    throw new RuntimeException(ex);
                }
            });
            Thread.sleep(200);

            sendPing(endpoint.getOutputStream());

            assertEquals(HttpURLConnection.HTTP_OK, response.get(10, TimeUnit.SECONDS).getCode());
        } finally {
            endpoint.close();
        }
    }

    private static URL dockerEngineUrl() throws IOException {
        return new URL(null, DOCKER_ENGINE_NAMED_PIPE_URL, new NamedPipeURLStreamHandler());
    }

    private static void sendPing(OutputStream os) throws IOException {
        os.write(("GET /_ping HTTP/1.1\r\n"
                + "Host: localhost\r\n\r\n").getBytes(StandardCharsets.ISO_8859_1)); // NOI18N
        os.flush();
    }

    private static boolean isPipeAvailable(String name) {
        // listing the pipes does not connect to them, unlike File.exists()
        try (DirectoryStream<Path> pipes = Files.newDirectoryStream(Path.of("\\\\.\\pipe\\"))) { // NOI18N
            for (Path pipe : pipes) {
                if (name.equals(pipe.getFileName().toString())) {
                    return true;
                }
            }
        } catch (IOException ex) {
            // no pipes
        }
        return false;
    }
}
