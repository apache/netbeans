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

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.StandardProtocolFamily;
import java.net.UnixDomainSocketAddress;
import java.nio.ByteBuffer;
import java.nio.channels.ClosedChannelException;
import java.nio.channels.ServerSocketChannel;
import java.nio.channels.SocketChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.Phaser;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.netbeans.modules.acp.mcp.spi.McpCallContext;

/**
 * MCP over a Unix domain socket, for clients that only speak stdio: they start
 * the proxy jar, which relays their stdin and stdout to this socket. Framing is
 * MCP's stdio framing, one JSON-RPC message per line.
 * <p>
 * The first line of a connection is the handshake
 * {@code {"netbeansMcp":"connect","version":"1.0","token":"..."}}; the server
 * answers {@code {"netbeansMcp":"ready","version":"1.0","pid":...}} or
 * {@code {"netbeansMcp":"error","message":"..."}} and closes. The token is a
 * session token of {@link McpSessionTokens}, so a connection gets the tools of
 * its session and ends when the session's token is revoked. The socket lies in
 * an owner-only folder and is itself owner-only where the file system has
 * POSIX permissions.
 */
final class McpSocketServer {

    static final String VERSION = "1.0"; // NOI18N
    /** System property naming the folder of the socket. */
    static final String DIR_PROPERTY = "netbeans.mcp.ide.dir"; // NOI18N
    /** Environment variable naming the folder of the socket, read after the system property. */
    static final String DIR_ENV = "NETBEANS_MCP_IDE_DIR"; // NOI18N

    private static final Logger LOG = Logger.getLogger(McpSocketServer.class.getName());
    private static final String SOCKET_SUFFIX = ".sock"; // NOI18N
    /** The limit of a socket path is 104 bytes on macOS and 108 on Linux; keep a margin. */
    private static final int MAX_SOCKET_PATH_BYTES = 100;
    private static final int MAX_HANDSHAKE_BYTES = 64 * 1024;
    private static final int MAX_MESSAGE_BYTES = 32 * 1024 * 1024;
    private static final int MAX_WORKERS = 8;
    private static final Set<PosixFilePermission> OWNER_DIR = PosixFilePermissions.fromString("rwx------"); // NOI18N
    private static final Set<PosixFilePermission> OWNER_FILE = PosixFilePermissions.fromString("rw-------"); // NOI18N

    private final McpSessionTokens tokens;
    private final McpMessageHandler handler;
    private final ObjectMapper mapper = new ObjectMapper();
    private final Set<SocketChannel> connections = ConcurrentHashMap.newKeySet();
    private ServerSocketChannel server;
    private ExecutorService connectionThreads;
    private ThreadPoolExecutor workers;
    private Path socketPath;
    private Path temporaryDirectory;

    McpSocketServer(McpSessionTokens tokens, McpMessageHandler handler) {
        this.tokens = tokens;
        this.handler = handler;
    }

    /**
     * The folder of the socket: the system property {@value #DIR_PROPERTY}, else
     * the environment variable {@value #DIR_ENV}, else {@code ~/.netbeans-mcp/ide}.
     * It also holds the copy of the proxy ({@link McpProxyJar}), so a sandboxed
     * agent needs access to this one folder only. Sandboxes commonly expose a
     * folder only if it exists when they start: it is created with the IDE
     * ({@link McpServerStartup}), before any agent.
     */
    static Path defaultDirectory() {
        String configured = System.getProperty(DIR_PROPERTY);
        if (configured == null || configured.isBlank()) {
            configured = System.getenv(DIR_ENV);
        }
        if (configured != null && !configured.isBlank()) {
            return Path.of(configured);
        }
        return Path.of(System.getProperty("user.home"), ".netbeans-mcp", "ide"); // NOI18N
    }

    /**
     * Listens in the given folder, on {@code <pid>.sock}, or in an owner-only
     * temporary folder if that path is too long for a socket. Removes the sockets
     * of IDEs that have ended.
     *
     * @return the path of the socket
     */
    synchronized Path start(Path directory) throws IOException {
        if (server != null) {
            return socketPath;
        }
        createOwnerOnlyDirectory(directory);
        removeStaleSockets(directory);
        long pid = ProcessHandle.current().pid();
        Path path = directory.toAbsolutePath().resolve(pid + SOCKET_SUFFIX);
        if (path.toString().getBytes(StandardCharsets.UTF_8).length > MAX_SOCKET_PATH_BYTES) {
            temporaryDirectory = isPosix()
                    ? Files.createTempDirectory("nb-mcp", PosixFilePermissions.asFileAttribute(OWNER_DIR)) // NOI18N
                    : Files.createTempDirectory("nb-mcp"); // NOI18N
            LOG.log(Level.WARNING, "MCP socket path {0} is too long, using {1}: a sandboxed agent"
                    + " reaches the socket only if the sandbox exposes that folder; set {2} to a shorter folder",
                    new Object[]{path, temporaryDirectory, DIR_PROPERTY});
            path = temporaryDirectory.resolve(pid + SOCKET_SUFFIX);
        }
        Files.deleteIfExists(path);
        ServerSocketChannel channel = ServerSocketChannel.open(StandardProtocolFamily.UNIX);
        try {
            channel.bind(UnixDomainSocketAddress.of(path));
            if (isPosix()) {
                Files.setPosixFilePermissions(path, OWNER_FILE);
            }
        } catch (IOException | RuntimeException ex) {
            channel.close();
            Files.deleteIfExists(path);
            deleteTemporaryDirectory();
            throw ex;
        }
        server = channel;
        socketPath = path;
        connectionThreads = Executors.newCachedThreadPool(daemon("MCP-Socket-Connection")); // NOI18N
        workers = new ThreadPoolExecutor(MAX_WORKERS, MAX_WORKERS, 60, TimeUnit.SECONDS,
                new LinkedBlockingQueue<>(), daemon("MCP-Socket-Worker")); // NOI18N
        workers.allowCoreThreadTimeOut(true);
        Thread acceptor = new Thread(() -> accept(channel), "MCP-Socket-Acceptor"); // NOI18N
        acceptor.setDaemon(true);
        acceptor.start();
        LOG.log(Level.INFO, "MCP socket server listening on {0}", path);
        return path;
    }

    synchronized void stop() {
        if (server == null) {
            return;
        }
        try {
            server.close();
        } catch (IOException ex) {
            LOG.log(Level.FINE, "Closing the MCP socket failed", ex);
        }
        server = null;
        for (SocketChannel connection : connections) {
            closeQuietly(connection);
        }
        connections.clear();
        connectionThreads.shutdownNow();
        workers.shutdownNow();
        connectionThreads = null;
        workers = null;
        try {
            Files.deleteIfExists(socketPath);
        } catch (IOException ex) {
            LOG.log(Level.FINE, "Removing the MCP socket failed", ex);
        }
        deleteTemporaryDirectory();
        socketPath = null;
        LOG.info("MCP socket server stopped");
    }

    synchronized boolean isRunning() {
        return server != null;
    }

    synchronized Path getSocketPath() {
        return socketPath;
    }

    private void accept(ServerSocketChannel channel) {
        while (channel.isOpen()) {
            SocketChannel connection;
            try {
                connection = channel.accept();
            } catch (ClosedChannelException ex) {
                return;
            } catch (IOException ex) {
                LOG.log(Level.WARNING, "MCP socket accept failed", ex);
                return;
            }
            ExecutorService threads;
            ExecutorService pool;
            synchronized (this) {
                threads = server == channel ? connectionThreads : null;
                pool = workers;
            }
            if (threads == null) {
                closeQuietly(connection);
                return;
            }
            connections.add(connection);
            try {
                threads.execute(() -> serve(connection, pool));
            } catch (RejectedExecutionException ex) {
                connections.remove(connection);
                closeQuietly(connection);
            }
        }
    }

    private void serve(SocketChannel connection, ExecutorService pool) {
        LineReader reader = new LineReader(connection);
        Phaser inFlight = new Phaser(1);
        try {
            String token = handshake(connection, reader.readLine(MAX_HANDSHAKE_BYTES));
            if (token == null) {
                return;
            }
            String line;
            while ((line = reader.readLine(MAX_MESSAGE_BYTES)) != null) {
                if (line.isBlank()) {
                    continue;
                }
                if (tokens.contextOf(token) == null) {
                    LOG.fine("MCP socket session ended: its token was revoked");
                    return;
                }
                String message = line;
                inFlight.register();
                try {
                    pool.execute(() -> {
                        try {
                            answer(connection, token, message);
                        } finally {
                            inFlight.arriveAndDeregister();
                        }
                    });
                } catch (RejectedExecutionException ex) {
                    // The server is stopping.
                    inFlight.arriveAndDeregister();
                    return;
                }
            }
            // The client closed its side: answer what is in flight, then close.
            inFlight.arriveAndAwaitAdvance();
        } catch (MessageTooLargeException ex) {
            LOG.log(Level.WARNING, "MCP socket message too large, closing the connection");
            write(connection, "{\"jsonrpc\":\"2.0\",\"id\":null,\"error\":" // NOI18N
                    + "{\"code\":-32600,\"message\":\"Invalid request: message too large\"}}"); // NOI18N
        } catch (IOException ex) {
            LOG.log(Level.FINE, "MCP socket connection ended", ex);
        } finally {
            connections.remove(connection);
            closeQuietly(connection);
        }
    }

    /** @return the session token, or {@code null} if the connection was refused */
    private String handshake(SocketChannel connection, String line) {
        if (line == null) {
            return null;
        }
        String problem;
        String token = null;
        try {
            JsonNode hello = mapper.readTree(line);
            String version = hello == null ? "" : hello.path("version").asText(); // NOI18N
            if (hello == null || !"connect".equals(hello.path("netbeansMcp").asText())) { // NOI18N
                problem = "invalid handshake"; // NOI18N
            } else if (!majorVersion(VERSION).equals(majorVersion(version))) {
                problem = "version mismatch: the IDE speaks " + VERSION + ", the proxy " + version; // NOI18N
            } else if (tokens.contextOf(hello.path("token").asText(null)) == null) { // NOI18N
                problem = "unknown or revoked session token"; // NOI18N
            } else {
                problem = null;
                token = hello.path("token").asText(); // NOI18N
            }
        } catch (IOException ex) {
            problem = "invalid handshake"; // NOI18N
        }
        Map<String, Object> answer = new LinkedHashMap<>();
        if (problem == null) {
            answer.put("netbeansMcp", "ready"); // NOI18N
            answer.put("version", VERSION); // NOI18N
            answer.put("pid", ProcessHandle.current().pid()); // NOI18N
        } else {
            LOG.log(Level.INFO, "MCP socket connection refused: {0}", problem);
            answer.put("netbeansMcp", "error"); // NOI18N
            answer.put("message", problem); // NOI18N
        }
        try {
            if (!write(connection, mapper.writeValueAsString(answer))) {
                return null;
            }
        } catch (IOException ex) {
            return null;
        }
        return token;
    }

    private void answer(SocketChannel connection, String token, String message) {
        McpCallContext context = tokens.contextOf(token);
        if (context == null) {
            closeQuietly(connection);
            return;
        }
        String response = handler.handle(message, context);
        if (response != null) {
            write(connection, response);
        }
    }

    /** Writes one line; answers of parallel requests must not interleave. */
    private boolean write(SocketChannel connection, String line) {
        ByteBuffer buffer = ByteBuffer.wrap((line + "\n").getBytes(StandardCharsets.UTF_8)); // NOI18N
        synchronized (connection) {
            try {
                while (buffer.hasRemaining()) {
                    connection.write(buffer);
                }
                return true;
            } catch (IOException ex) {
                LOG.log(Level.FINE, "MCP socket write failed", ex);
                closeQuietly(connection);
                return false;
            }
        }
    }

    private static String majorVersion(String version) {
        int dot = version.indexOf('.');
        return dot < 0 ? version : version.substring(0, dot);
    }

    /** Creates the folder if needed and keeps it owner-only. */
    static void createOwnerOnlyDirectory(Path directory) throws IOException {
        if (isPosix()) {
            if (!Files.isDirectory(directory)) {
                Files.createDirectories(directory, PosixFilePermissions.asFileAttribute(OWNER_DIR));
            }
            Files.setPosixFilePermissions(directory, OWNER_DIR);
        } else {
            Files.createDirectories(directory);
        }
    }

    /** Removes {@code <pid>.sock} files whose process has ended. */
    private static void removeStaleSockets(Path directory) {
        long self = ProcessHandle.current().pid();
        try (DirectoryStream<Path> sockets = Files.newDirectoryStream(directory, "*" + SOCKET_SUFFIX)) { // NOI18N
            for (Path socket : sockets) {
                String name = socket.getFileName().toString();
                long pid;
                try {
                    pid = Long.parseLong(name.substring(0, name.length() - SOCKET_SUFFIX.length()));
                } catch (NumberFormatException ex) {
                    continue;
                }
                // The socket of this process is replaced when it binds.
                if (pid == self || ProcessHandle.of(pid).map(ProcessHandle::isAlive).orElse(false)) {
                    continue;
                }
                LOG.log(Level.FINE, "Removing stale MCP socket {0}", socket);
                Files.deleteIfExists(socket);
            }
        } catch (IOException ex) {
            LOG.log(Level.FINE, "Could not clean up stale MCP sockets", ex);
        }
    }

    private void deleteTemporaryDirectory() {
        if (temporaryDirectory != null) {
            try {
                Files.deleteIfExists(temporaryDirectory);
            } catch (IOException ex) {
                LOG.log(Level.FINE, "Removing the MCP socket folder failed", ex);
            }
            temporaryDirectory = null;
        }
    }

    private static boolean isPosix() {
        return FileSystems.getDefault().supportedFileAttributeViews().contains("posix"); // NOI18N
    }

    private static ThreadFactory daemon(String name) {
        return runnable -> {
            Thread thread = new Thread(runnable, name);
            thread.setDaemon(true);
            return thread;
        };
    }

    private static void closeQuietly(SocketChannel channel) {
        try {
            channel.close();
        } catch (IOException ex) {
            LOG.log(Level.FINE, "Closing an MCP socket connection failed", ex);
        }
    }

    private static final class MessageTooLargeException extends IOException {
        private static final long serialVersionUID = 1L;
    }

    /** Splits the bytes of a channel into UTF-8 lines. */
    private static final class LineReader {

        private final SocketChannel channel;
        private final ByteBuffer buffer = ByteBuffer.allocate(8192);
        private final ByteArrayOutputStream line = new ByteArrayOutputStream();

        LineReader(SocketChannel channel) {
            this.channel = channel;
            buffer.flip();
        }

        /** @return the next line without its terminator, or {@code null} at the end of the stream */
        String readLine(int maxBytes) throws IOException {
            line.reset();
            while (true) {
                while (buffer.hasRemaining()) {
                    byte b = buffer.get();
                    if (b == '\n') {
                        return text();
                    }
                    if (line.size() == maxBytes) {
                        throw new MessageTooLargeException();
                    }
                    line.write(b);
                }
                buffer.clear();
                int read = channel.read(buffer);
                buffer.flip();
                if (read < 0) {
                    return line.size() == 0 ? null : text();
                }
            }
        }

        private String text() {
            String text = line.toString(StandardCharsets.UTF_8);
            return text.endsWith("\r") ? text.substring(0, text.length() - 1) : text; // NOI18N
        }
    }
}
