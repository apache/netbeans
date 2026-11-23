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
package org.netbeans.modules.acp.mcp.proxy;

import java.io.ByteArrayOutputStream;
import java.io.FileDescriptor;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PrintStream;
import java.net.StandardProtocolFamily;
import java.net.UnixDomainSocketAddress;
import java.nio.ByteBuffer;
import java.nio.channels.SocketChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Lets an MCP client that only speaks stdio reach the MCP server of a running
 * NetBeans: connects to the IDE's Unix domain socket, authenticates with the
 * session token and then relays stdin to the socket and the socket to stdout.
 * Both sides frame messages the same way (one JSON-RPC message per line), so
 * the relay copies bytes and never parses a message.
 * <p>
 * Dependency-free and compiled for Java 17, so that any JDK 17 or later can run
 * it: {@code java -jar netbeans-mcp-proxy.jar --socket <path>}, with the token in
 * the environment variable {@value #TOKEN_ENV}.
 */
public final class McpStdioProxy {

    static final String VERSION = "1.0"; // NOI18N
    static final String TOKEN_ENV = "NETBEANS_MCP_TOKEN"; // NOI18N

    static final int EXIT_OK = 0;
    static final int EXIT_DISCONNECTED = 1;
    static final int EXIT_USAGE = 2;
    static final int EXIT_UNREACHABLE = 3;
    static final int EXIT_REFUSED = 4;

    private static final String NAME = "netbeans-mcp-proxy"; // NOI18N
    private static final int MAX_HANDSHAKE_BYTES = 64 * 1024;
    private static final Pattern READY = Pattern.compile("\"netbeansMcp\"\\s*:\\s*\"ready\""); // NOI18N
    private static final Pattern MESSAGE = Pattern.compile("\"message\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\""); // NOI18N

    private McpStdioProxy() {
    }

    public static void main(String[] args) {
        // Unbuffered: every chunk read from the socket must reach the client at once.
        OutputStream stdout = new FileOutputStream(FileDescriptor.out);
        System.exit(run(args, System.getenv(TOKEN_ENV), System.in, stdout, System.err));
    }

    static int run(String[] args, String token, InputStream in, OutputStream out, PrintStream err) {
        String socket = null;
        for (int i = 0; i < args.length; i++) {
            switch (args[i]) {
                case "--version" -> { // NOI18N
                    PrintStream version = new PrintStream(out, true, StandardCharsets.UTF_8);
                    version.println(NAME + " " + VERSION);
                    return EXIT_OK;
                }
                case "--socket" -> { // NOI18N
                    if (i + 1 == args.length) {
                        return usage(err, "--socket needs a path"); // NOI18N
                    }
                    socket = args[++i];
                }
                default -> {
                    return usage(err, "unknown argument: " + args[i]); // NOI18N
                }
            }
        }
        if (socket == null) {
            return usage(err, "--socket is required"); // NOI18N
        }
        if (token == null || token.isEmpty()) {
            return usage(err, TOKEN_ENV + " is not set"); // NOI18N
        }

        SocketChannel channel;
        try {
            channel = SocketChannel.open(StandardProtocolFamily.UNIX);
            channel.connect(UnixDomainSocketAddress.of(Path.of(socket)));
        } catch (IOException | RuntimeException ex) {
            err.println(NAME + ": cannot reach NetBeans at " + socket + " (is the IDE running?): " + ex.getMessage()); // NOI18N
            return EXIT_UNREACHABLE;
        }
        try (channel) {
            String reply;
            try {
                writeFully(channel, ("{\"netbeansMcp\":\"connect\",\"version\":\"" + VERSION // NOI18N
                        + "\",\"token\":\"" + jsonEscape(token) + "\"}\n").getBytes(StandardCharsets.UTF_8)); // NOI18N
                reply = readLine(channel);
            } catch (IOException ex) {
                err.println(NAME + ": connection to NetBeans failed: " + ex.getMessage()); // NOI18N
                return EXIT_UNREACHABLE;
            }
            if (reply == null || !READY.matcher(reply).find()) {
                err.println(NAME + ": NetBeans refused the connection: " + errorMessage(reply)); // NOI18N
                return EXIT_REFUSED;
            }
            return relay(channel, in, out, err);
        } catch (IOException ex) {
            return EXIT_DISCONNECTED;
        }
    }

    /** Copies stdin to the socket on a daemon thread and the socket to stdout on this one. */
    private static int relay(SocketChannel channel, InputStream in, OutputStream out, PrintStream err) {
        AtomicBoolean inputClosed = new AtomicBoolean();
        Thread input = new Thread(() -> {
            byte[] buffer = new byte[8192];
            try {
                int n;
                while ((n = in.read(buffer)) >= 0) {
                    writeFully(channel, ByteBuffer.wrap(buffer, 0, n));
                }
                inputClosed.set(true);
                // The server answers what is in flight, then closes its side.
                channel.shutdownOutput();
            } catch (IOException ex) {
                // The socket side ends the relay and reports it.
            }
        }, NAME + "-stdin"); // NOI18N
        input.setDaemon(true);
        input.start();

        ByteBuffer buffer = ByteBuffer.allocate(8192);
        try {
            while (channel.read(buffer) >= 0) {
                buffer.flip();
                out.write(buffer.array(), 0, buffer.limit());
                out.flush();
                buffer.clear();
            }
        } catch (IOException ex) {
            err.println(NAME + ": connection to NetBeans lost: " + ex.getMessage()); // NOI18N
            return EXIT_DISCONNECTED;
        }
        if (inputClosed.get()) {
            return EXIT_OK;
        }
        err.println(NAME + ": NetBeans closed the connection"); // NOI18N
        return EXIT_DISCONNECTED;
    }

    /** Reads the handshake answer byte by byte, so that nothing after it is consumed. */
    private static String readLine(SocketChannel channel) throws IOException {
        ByteArrayOutputStream line = new ByteArrayOutputStream();
        ByteBuffer one = ByteBuffer.allocate(1);
        while (line.size() < MAX_HANDSHAKE_BYTES) {
            one.clear();
            if (channel.read(one) < 0) {
                return line.size() == 0 ? null : line.toString(StandardCharsets.UTF_8);
            }
            byte b = one.get(0);
            if (b == '\n') {
                return line.toString(StandardCharsets.UTF_8);
            }
            line.write(b);
        }
        throw new IOException("handshake answer too long"); // NOI18N
    }

    private static void writeFully(SocketChannel channel, byte[] bytes) throws IOException {
        writeFully(channel, ByteBuffer.wrap(bytes));
    }

    private static void writeFully(SocketChannel channel, ByteBuffer buffer) throws IOException {
        while (buffer.hasRemaining()) {
            channel.write(buffer);
        }
    }

    private static String errorMessage(String reply) {
        if (reply == null) {
            return "no answer"; // NOI18N
        }
        Matcher matcher = MESSAGE.matcher(reply);
        return matcher.find() ? matcher.group(1).replaceAll("\\\\(.)", "$1") : reply; // NOI18N
    }

    static String jsonEscape(String value) {
        StringBuilder escaped = new StringBuilder(value.length());
        for (char c : value.toCharArray()) {
            switch (c) {
                case '"' -> escaped.append("\\\""); // NOI18N
                case '\\' -> escaped.append("\\\\"); // NOI18N
                default -> {
                    if (c < 0x20) {
                        escaped.append(String.format("\\u%04x", (int) c)); // NOI18N
                    } else {
                        escaped.append(c);
                    }
                }
            }
        }
        return escaped.toString();
    }

    private static int usage(PrintStream err, String problem) {
        err.println(NAME + ": " + problem);
        err.println("usage: " + TOKEN_ENV + "=<token> java -jar " + NAME + ".jar --socket <path>"); // NOI18N
        return EXIT_USAGE;
    }
}
