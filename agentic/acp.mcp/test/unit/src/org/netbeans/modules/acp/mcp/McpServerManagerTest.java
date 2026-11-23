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

import java.io.IOException;
import java.net.BindException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.netbeans.junit.NbTestCase;

/** The HTTP server's moves between endpoints, and what the user is told when one fails. */
public class McpServerManagerTest extends NbTestCase {

    private static final String REFUSED = "refused"; // NOI18N
    private static final McpHttpEndpoint MOVED = new McpHttpEndpoint("127.0.0.1", 0, "/moved");

    private final List<String> notifications = new ArrayList<>();
    private final List<String> warnings = new ArrayList<>();
    private RefusingHttpServer http;
    private McpServerManager manager;

    public McpServerManagerTest(String name) {
        super(name);
    }

    /** A start of the server: the endpoint as configured, and the port to bind. */
    private record Attempt(McpHttpEndpoint endpoint, int port) { }

    /** Attempt to start the endpoint on its own port, any free one for {@link McpHttpEndpoint#ANY_PORT}. */
    private static Attempt at(McpHttpEndpoint endpoint) {
        return new Attempt(endpoint, endpoint.port());
    }

    private static Attempt at(McpHttpEndpoint endpoint, int port) {
        return new Attempt(endpoint, port);
    }

    /** Refuses to listen at the given endpoints and ports, as if the ports were in use. */
    private static final class RefusingHttpServer extends McpHttpServer {

        final Set<Attempt> refused = new HashSet<>();
        /** Starts that fail with a runtime exception, as a bug would. */
        final Set<Attempt> broken = new HashSet<>();
        final List<Attempt> attempts = new ArrayList<>();
        /** Starts that succeed without listening, for addresses the test machine may not have. */
        final Set<Attempt> pretended = new HashSet<>();
        /** When set, start() holds its lock and the manager's until released, as a slow DNS lookup would. */
        volatile CountDownLatch entered;
        volatile CountDownLatch release;

        RefusingHttpServer(McpSessionTokens tokens, McpMessageHandler handler) {
            super(tokens, handler);
        }

        @Override
        public synchronized void start(McpHttpEndpoint endpoint, int port) throws IOException {
            Attempt attempt = at(endpoint, port);
            attempts.add(attempt);
            if (release != null) {
                entered.countDown();
                try {
                    release.await();
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                }
            }
            if (refused.contains(attempt)) {
                throw new BindException(REFUSED);
            }
            if (broken.contains(attempt)) {
                throw new IllegalStateException(REFUSED);
            }
            if (pretended.contains(attempt)) {
                return;
            }
            super.start(endpoint, port);
        }
    }

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        manager = new McpServerManager((tokens, handler) -> http = new RefusingHttpServer(tokens, handler),
                notifications::add, warnings::add);
    }

    @Override
    protected void tearDown() throws Exception {
        try {
            manager.stop();
        } finally {
            super.tearDown();
        }
    }

    public void testStartFailureIsNotified() {
        http.refused.add(at(McpHttpEndpoint.DEFAULT));
        assertNull(manager.ensureHttpRunning(McpHttpEndpoint.DEFAULT));
        assertEquals(List.of(Bundle.MSG_HttpStartFailed("http://127.0.0.1:*/mcp", REFUSED)), notifications);
    }

    /** Each session tries again, but the user is told once while the endpoint stays the same. */
    public void testRepeatedStartFailureIsNotifiedOnce() {
        http.refused.add(at(McpHttpEndpoint.DEFAULT));
        for (int i = 0; i < 3; i++) {
            assertNull(manager.ensureHttpRunning(McpHttpEndpoint.DEFAULT));
        }
        assertEquals("Each session tries again", 3, http.attempts.size());
        assertEquals(List.of(Bundle.MSG_HttpStartFailed("http://127.0.0.1:*/mcp", REFUSED)), notifications);

        http.refused.add(at(MOVED));
        assertNull(manager.ensureHttpRunning(MOVED));
        assertNull(manager.ensureHttpRunning(MOVED));
        assertEquals("Another endpoint is notified, once", List.of(
                Bundle.MSG_HttpStartFailed("http://127.0.0.1:*/mcp", REFUSED),
                Bundle.MSG_HttpStartFailed("http://127.0.0.1:*/moved", REFUSED)), notifications);
    }

    /** Once the server started, a later failure at the same endpoint is news again. */
    public void testStartFailureIsNotifiedAgainAfterASuccess() {
        http.refused.add(at(McpHttpEndpoint.DEFAULT));
        assertNull(manager.ensureHttpRunning(McpHttpEndpoint.DEFAULT));
        http.refused.clear();
        assertNotNull(manager.ensureHttpRunning(McpHttpEndpoint.DEFAULT));
        http.stop();
        http.refused.add(at(McpHttpEndpoint.DEFAULT));
        assertNull(manager.ensureHttpRunning(McpHttpEndpoint.DEFAULT));
        assertNull(manager.ensureHttpRunning(McpHttpEndpoint.DEFAULT));
        assertEquals(2, notifications.size());
    }

    /** The options panel reads them on the EDT: they must not wait for a start, a stop or a move. */
    public void testGettersDoNotWaitForAStart() throws Exception {
        String url = manager.ensureHttpRunning(McpHttpEndpoint.DEFAULT);
        http.entered = new CountDownLatch(1);
        http.release = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<?> move = executor.submit(() -> manager.applyHttpEndpoint(MOVED));
            assertTrue(http.entered.await(10, TimeUnit.SECONDS));
            Future<String> read = executor.submit(
                    () -> manager.getHttpUrl() + " " + manager.getHttpEndpoint());
            assertEquals("Read while the move holds the lock", "null null", read.get(5, TimeUnit.SECONDS));
            http.release.countDown();
            move.get(10, TimeUnit.SECONDS);
            assertTrue(manager.getHttpUrl(), manager.getHttpUrl().endsWith("/moved"));
            assertFalse(url.equals(manager.getHttpUrl()));
        } finally {
            http.release.countDown();
            executor.shutdownNow();
        }
    }

    public void testUnchangedEndpointDoesNotRestart() {
        String url = manager.ensureHttpRunning(McpHttpEndpoint.DEFAULT);
        manager.applyHttpEndpoint(McpHttpEndpoint.DEFAULT);
        assertEquals(url, manager.getHttpUrl());
        assertEquals(List.of(at(McpHttpEndpoint.DEFAULT)), http.attempts);
        assertTrue(notifications.isEmpty());
    }

    public void testStoppedServerIsNotStarted() {
        manager.applyHttpEndpoint(MOVED);
        assertNull(manager.getHttpUrl());
        assertTrue(http.attempts.isEmpty());
        assertTrue(notifications.isEmpty());
    }

    public void testMoves() {
        manager.ensureHttpRunning(McpHttpEndpoint.DEFAULT);
        manager.applyHttpEndpoint(MOVED);
        assertTrue(manager.getHttpUrl(), manager.getHttpUrl().endsWith("/moved"));
        assertEquals(MOVED, http.getEndpoint());
        assertTrue(notifications.isEmpty());
    }

    /** With a port really in use: the agents keep the former URL, port included, and their tokens. */
    public void testGoesBackToTheFormerUrlWhenThePortIsInUse() throws Exception {
        String url = manager.ensureHttpRunning(McpHttpEndpoint.DEFAULT);
        String bearer = manager.createSession(null, null, List.of());
        int formerPort = URI.create(url).getPort();
        McpHttpEndpoint busyEndpoint;
        try (ServerSocket busy = new ServerSocket(0, 0, InetAddress.getByName("127.0.0.1"))) {
            busyEndpoint = new McpHttpEndpoint("127.0.0.1", busy.getLocalPort(), "/busy");
            manager.applyHttpEndpoint(busyEndpoint);
        }
        assertEquals(url, manager.getHttpUrl());
        assertEquals("The former port is reused, not any free one",
                List.of(at(McpHttpEndpoint.DEFAULT), at(busyEndpoint), at(McpHttpEndpoint.DEFAULT, formerPort)),
                http.attempts);
        assertEquals("The server still reports the endpoint as configured", McpHttpEndpoint.DEFAULT,
                manager.getHttpEndpoint());
        assertNotNull("Tokens survive the restarts", manager.createSession(null, null, List.of()));
        manager.removeSession(bearer);

        assertEquals(1, notifications.size());
        String[] expected = Bundle.MSG_HttpMoveFailed(busyEndpoint.describe(), "@@", url).split("@@");
        String notification = notifications.get(0);
        assertTrue(notification, notification.startsWith(expected[0]));
        assertTrue(notification, notification.contains(":" + busyEndpoint.port()));
        assertTrue(notification, notification.endsWith(expected[1]));
    }

    /**
     * After a failed move, the server runs at the former endpoint as configured:
     * applying that endpoint again, as Restore Defaults does, restarts nothing.
     */
    public void testFormerEndpointIsKeptAfterAFailedMove() {
        String url = manager.ensureHttpRunning(McpHttpEndpoint.DEFAULT);
        http.refused.add(at(MOVED));
        manager.applyHttpEndpoint(MOVED);
        assertEquals(url, manager.getHttpUrl());
        assertEquals(McpHttpEndpoint.DEFAULT, manager.getHttpEndpoint());
        int attempts = http.attempts.size();

        manager.applyHttpEndpoint(McpHttpEndpoint.DEFAULT);
        assertEquals("Not restarted", attempts, http.attempts.size());
        assertEquals(url, manager.getHttpUrl());
        assertEquals("Only the failed move was notified", 1, notifications.size());
    }

    /** Beyond loopback, the user is warned once per endpoint that the server is reachable from the network. */
    /** A runtime exception, not only a bind failure, still goes back and tells the user. */
    public void testGoesBackAfterAnUnexpectedFailure() {
        String url = manager.ensureHttpRunning(McpHttpEndpoint.DEFAULT);
        http.broken.add(at(MOVED));

        manager.applyHttpEndpoint(MOVED);

        assertEquals(url, manager.getHttpUrl());
        assertEquals(McpHttpEndpoint.DEFAULT, manager.getHttpEndpoint());
        assertEquals(List.of(Bundle.MSG_HttpMoveFailed("http://127.0.0.1:*/moved",
                new IllegalStateException(REFUSED).toString(), url)), notifications);
    }

    public void testUnexpectedStartFailureIsNotified() {
        http.broken.add(at(McpHttpEndpoint.DEFAULT));

        assertNull(manager.ensureHttpRunning(McpHttpEndpoint.DEFAULT));

        assertEquals(List.of(Bundle.MSG_HttpStartFailed("http://127.0.0.1:*/mcp",
                new IllegalStateException(REFUSED).toString())), notifications);
    }

    public void testRemoteEndpointIsWarnedOnce() {
        McpHttpEndpoint lan = new McpHttpEndpoint("192.168.1.5", McpHttpEndpoint.ANY_PORT, "/mcp");
        http.pretended.add(at(lan));
        manager.ensureHttpRunning(lan);
        manager.ensureHttpRunning(lan);
        assertEquals(2, http.attempts.size());
        assertEquals(List.of(Bundle.MSG_HttpRemote("http://192.168.1.5:*/mcp")), warnings);

        assertNotNull(manager.ensureHttpRunning(McpHttpEndpoint.DEFAULT));
        assertEquals("Loopback is not warned about", 1, warnings.size());
        assertTrue(notifications.isEmpty());
    }

    /** The former port was taken meanwhile: the server goes back to any free port of the former endpoint. */
    public void testGoesBackToAnyFreePortWhenTheFormerPortIsTaken() {
        String url = manager.ensureHttpRunning(McpHttpEndpoint.DEFAULT);
        Attempt formerPort = at(McpHttpEndpoint.DEFAULT, URI.create(url).getPort());
        http.refused.add(at(MOVED));
        http.refused.add(formerPort);

        manager.applyHttpEndpoint(MOVED);

        assertEquals(List.of(at(McpHttpEndpoint.DEFAULT), at(MOVED), formerPort, at(McpHttpEndpoint.DEFAULT)),
                http.attempts);
        assertEquals(McpHttpEndpoint.DEFAULT, http.getEndpoint());
        assertEquals(List.of(Bundle.MSG_HttpMoveFailed("http://127.0.0.1:*/moved", REFUSED, manager.getHttpUrl())),
                notifications);
    }

    /** Neither the new endpoint nor the former fixed one: the server stays stopped, and says so. */
    public void testNorGoBackWithFixedPort() throws Exception {
        McpHttpEndpoint fixed = new McpHttpEndpoint("127.0.0.1", freePort(), "/mcp");
        String url = manager.ensureHttpRunning(fixed);
        http.refused.add(at(MOVED));
        http.refused.add(at(fixed));

        manager.applyHttpEndpoint(MOVED);

        assertNull(manager.getHttpUrl());
        assertEquals("A fixed former port is tried once", List.of(at(fixed), at(MOVED), at(fixed)), http.attempts);
        assertEquals(List.of(Bundle.MSG_HttpMoveFailedStopped("http://127.0.0.1:*/moved", REFUSED, url)),
                notifications);

        assertNull(manager.ensureHttpRunning(MOVED));
        assertEquals("Sessions failing on the endpoint the user was told about do not notify it again",
                1, notifications.size());

        http.refused.clear();
        assertNotNull("A later session starts the server again", manager.ensureHttpRunning(fixed));
    }

    /** Neither the new endpoint, nor the former port, nor any free one: the server stays stopped. */
    public void testNorGoBackWithAnyPort() {
        String url = manager.ensureHttpRunning(McpHttpEndpoint.DEFAULT);
        Attempt formerPort = at(McpHttpEndpoint.DEFAULT, URI.create(url).getPort());
        http.refused.addAll(List.of(at(MOVED), formerPort, at(McpHttpEndpoint.DEFAULT)));

        manager.applyHttpEndpoint(MOVED);

        assertNull(manager.getHttpUrl());
        assertEquals(List.of(at(McpHttpEndpoint.DEFAULT), at(MOVED), formerPort, at(McpHttpEndpoint.DEFAULT)),
                http.attempts);
        assertEquals(List.of(Bundle.MSG_HttpMoveFailedStopped("http://127.0.0.1:*/moved", REFUSED, url)),
                notifications);
    }

    private static int freePort() throws IOException {
        try (ServerSocket socket = new ServerSocket(0, 0, InetAddress.getByName("127.0.0.1"))) {
            return socket.getLocalPort();
        }
    }
}
