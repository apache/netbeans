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
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.net.MalformedURLException;
import java.net.URL;
import java.net.URLConnection;
import java.nio.ByteBuffer;
import java.nio.channels.AsynchronousFileChannel;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Objects;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;

/**
 * Connection to a Windows named pipe given by an {@code npipe} URL, such as
 * {@code npipe:////./pipe/docker_engine} (the format used by {@code DOCKER_HOST}).
 * <p>
 * The pipe is opened for overlapped I/O, so one thread can read while another
 * one writes, as needed by attach and exec. Closing the connection aborts any
 * pending read or write.
 *
 * @author matteo
 */
public class NamedPipeURLConnection extends URLConnection {

    public static final String PROTOCOL = "npipe"; // NOI18N

    private final Path pipe;

    // @GuardedBy("this")
    private AsynchronousFileChannel channel;

    // @GuardedBy("this")
    private InputStream in;

    // @GuardedBy("this")
    private OutputStream out;

    // @GuardedBy("this")
    private boolean closed;

    public NamedPipeURLConnection(URL url) throws MalformedURLException {
        super(url);
        try {
            this.pipe = Path.of(getPipeName(url));
        } catch (InvalidPathException ex) {
            MalformedURLException mex = new MalformedURLException("Invalid named pipe: " + url); // NOI18N
            mex.initCause(ex);
            throw mex;
        }
    }

    /**
     * Returns the Windows name of the pipe the URL points to.
     *
     * @param url the {@code npipe} URL, either {@code npipe:////./pipe/name}
     *          or {@code npipe://./pipe/name}
     * @return the pipe name, such as {@code \\.\pipe\name}
     * @throws MalformedURLException if the URL does not point to a named pipe
     */
    public static String getPipeName(URL url) throws MalformedURLException {
        if (!PROTOCOL.equals(url.getProtocol())) {
            throw new MalformedURLException("Expected '" + PROTOCOL + "' protocol: " + url); // NOI18N
        }
        String host = url.getHost();
        String name;
        if (host == null || host.isEmpty()) {
            // npipe:////./pipe/name has no authority, the path is ////./pipe/name
            String path = url.getPath();
            int start = 0;
            while (start < path.length() && path.charAt(start) == '/') {
                start++;
            }
            name = "//" + path.substring(start); // NOI18N
        } else {
            name = "//" + host + url.getPath(); // NOI18N
        }
        name = name.replace('/', '\\');
        // \\server\pipe\name
        String[] parts = name.split("\\\\", -1); // NOI18N
        if (parts.length < 5 || !parts[0].isEmpty() || !parts[1].isEmpty() || parts[2].isEmpty()
                || !"pipe".equalsIgnoreCase(parts[3]) || parts[4].isEmpty()) { // NOI18N
            throw new MalformedURLException("Expected npipe:////<server>/pipe/<name>: " + url); // NOI18N
        }
        return name;
    }

    @Override
    public synchronized void connect() throws IOException {
        if (closed) {
            throw new IOException("Connection closed"); // NOI18N
        }
        if (channel != null) {
            return;
        }
        channel = AsynchronousFileChannel.open(pipe, StandardOpenOption.READ, StandardOpenOption.WRITE);
        in = new PipeInputStream();
        out = new PipeOutputStream();
        connected = true;
    }

    @Override
    public synchronized InputStream getInputStream() throws IOException {
        connect();
        return in;
    }

    @Override
    public synchronized OutputStream getOutputStream() throws IOException {
        connect();
        return out;
    }

    /**
     * Closes the pipe. Pending reads and writes fail; calling it again
     * has no effect.
     *
     * @throws IOException if the pipe cannot be closed
     */
    public void close() throws IOException {
        AsynchronousFileChannel toClose;
        synchronized (this) {
            if (closed) {
                return;
            }
            closed = true;
            toClose = channel;
            channel = null;
        }
        if (toClose != null) {
            toClose.close();
        }
    }

    private synchronized AsynchronousFileChannel getChannel() throws IOException {
        if (channel == null) {
            throw new IOException("Connection closed"); // NOI18N
        }
        return channel;
    }

    private static int await(Future<Integer> operation) throws IOException {
        try {
            return operation.get();
        } catch (InterruptedException ex) {
            operation.cancel(true);
            Thread.currentThread().interrupt();
            InterruptedIOException iex = new InterruptedIOException();
            iex.initCause(ex);
            throw iex;
        } catch (ExecutionException ex) {
            Throwable cause = ex.getCause();
            if (cause instanceof IOException ioe) {
                throw ioe;
            }
            throw new IOException(cause);
        }
    }

    private final class PipeInputStream extends InputStream {

        @Override
        public int read() throws IOException {
            byte[] b = new byte[1];
            int count = read(b, 0, 1);
            return count < 0 ? -1 : b[0] & 0xFF;
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            Objects.checkFromIndexSize(off, len, b.length);
            if (len == 0) {
                return 0;
            }
            ByteBuffer buffer = ByteBuffer.wrap(b, off, len);
            int count;
            do {
                // the position is ignored by pipes
                count = await(getChannel().read(buffer, 0));
            } while (count == 0);
            return count;
        }

        @Override
        public void close() throws IOException {
            NamedPipeURLConnection.this.close();
        }
    }

    private final class PipeOutputStream extends OutputStream {

        @Override
        public void write(int b) throws IOException {
            write(new byte[] {(byte) b}, 0, 1);
        }

        @Override
        public void write(byte[] b, int off, int len) throws IOException {
            Objects.checkFromIndexSize(off, len, b.length);
            ByteBuffer buffer = ByteBuffer.wrap(b, off, len);
            while (buffer.hasRemaining()) {
                // the position is ignored by pipes
                await(getChannel().write(buffer, 0));
            }
        }

        @Override
        public void close() throws IOException {
            NamedPipeURLConnection.this.close();
        }
    }
}
