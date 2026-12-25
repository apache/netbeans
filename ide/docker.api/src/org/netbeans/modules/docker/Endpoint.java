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

import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.net.URL;
import java.nio.channels.Channels;
import java.nio.channels.SocketChannel;

/**
 *
 * @author Petr Hejl
 */
public interface Endpoint extends Closeable {

    InputStream getInputStream() throws IOException;

    OutputStream getOutputStream() throws IOException;

    public static Endpoint forSocket(final Socket s) {
        return new Endpoint() {
            @Override
            public InputStream getInputStream() throws IOException {
                return s.getInputStream();
            }

            @Override
            public OutputStream getOutputStream() throws IOException {
                return s.getOutputStream();
            }

            @Override
            public void close() throws IOException {
                s.close();
            }
        };
    }

    public static Endpoint forSocketChannel(final SocketChannel channel) {
        return new Endpoint() {
            @Override
            public InputStream getInputStream() throws IOException {
                return Channels.newInputStream(channel);
            }

            @Override
            public OutputStream getOutputStream() throws IOException {
                return Channels.newOutputStream(channel);
            }

            @Override
            public void close() throws IOException {
                channel.close();
            }
        };
    }

    public static Endpoint forNamedPipe(URL url) throws IOException {
        NamedPipeURLConnection connection = new NamedPipeURLConnection(url);
        // fail early like the socket based endpoints do
        connection.connect();
        return new Endpoint() {
            @Override
            public InputStream getInputStream() throws IOException {
                return connection.getInputStream();
            }

            @Override
            public OutputStream getOutputStream() throws IOException {
                return connection.getOutputStream();
            }

            @Override
            public void close() throws IOException {
                connection.close();
            }
        };
    }
}
