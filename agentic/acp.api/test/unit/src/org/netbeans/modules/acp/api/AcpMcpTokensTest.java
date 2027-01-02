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
package org.netbeans.modules.acp.api;

import com.agentclientprotocol.sdk.spec.AcpSchema;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import junit.framework.TestCase;
import org.netbeans.modules.acp.spi.AcpMcpServerProvider;

public class AcpMcpTokensTest extends TestCase {

    private final List<String> revoked = new ArrayList<>();
    private final AcpMcpTokens tokens = new AcpMcpTokens(revoked::add);

    public AcpMcpTokensTest(String name) {
        super(name);
    }

    private static AcpSchema.McpServer http(String token) {
        return new AcpSchema.McpServerHttp("http-" + token, "http://localhost",
                List.of(new AcpSchema.HttpHeader("authorization", "Bearer " + token)));
    }

    public void testBearerTokensOfEveryTransport() {
        List<AcpSchema.McpServer> servers = List.of(
                http("h"),
                new AcpSchema.McpServerSse("sse", "http://localhost", List.of(
                        new AcpSchema.HttpHeader("Authorization", "Basic not-a-bearer"),
                        new AcpSchema.HttpHeader("Authorization", "Bearer s"))),
                new AcpSchema.McpServerStdio("stdio", "proxy", List.of(), List.of(
                        new AcpSchema.EnvVariable("OTHER", "not-a-token"),
                        new AcpSchema.EnvVariable(AcpMcpServerProvider.STDIO_BEARER_TOKEN_ENV, "t"))),
                new AcpSchema.McpServerHttp("no-headers", "http://localhost", null));
        assertEquals(Set.of("h", "s", "t"), AcpMcpTokens.bearerTokens(servers));
    }

    public void testATokenOutlivesAllButItsLastOwner() {
        tokens.own("request-1", List.of(http("shared"), http("one")), List.of(http("shared"), http("one")));
        tokens.transfer("request-1", "session-1");
        tokens.own("request-2", List.of(http("shared")), List.of(http("shared"), http("unused")));
        assertEquals("a token given but not used is revoked at once", List.of("unused"), revoked);
        tokens.transfer("request-2", "session-2");
        assertEquals(List.of("unused"), revoked);

        tokens.release("session-1");
        assertEquals("the shared token still has an owner", List.of("unused", "one"), revoked);
        tokens.release("session-2");
        assertEquals(List.of("unused", "one", "shared"), revoked);
        tokens.release("session-2");
        assertEquals("releasing twice revokes nothing more", 3, revoked.size());
    }

    public void testDiscardKeepsTokensOthersOwn() {
        tokens.own("session", List.of(http("kept")), List.of(http("kept")));
        tokens.discard(List.of(http("kept"), http("lost")));
        assertEquals(List.of("lost"), revoked);
    }

    public void testTransferReplacesWhatTheTargetHad() {
        tokens.own("session", List.of(http("old")), List.of());
        tokens.own("request", List.of(http("new")), List.of());
        tokens.transfer("request", "session");
        assertEquals(List.of("old"), revoked);
        tokens.transfer("nobody", "session");
        assertEquals("an owner with no tokens hands over none", List.of("old", "new"), revoked);
    }

    public void testReleaseAll() {
        tokens.own("a", List.of(http("x"), http("y")), List.of());
        tokens.own("b", List.of(http("y")), List.of());
        tokens.releaseAll();
        assertEquals(List.of("x", "y"), revoked);
        tokens.release("a");
        assertEquals(2, revoked.size());
    }
}
