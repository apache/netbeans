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
package org.netbeans.modules.java.lsp.server.protocol;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.Collections;
import org.eclipse.lsp4j.ClientCapabilities;
import org.eclipse.lsp4j.InitializeParams;
import org.eclipse.lsp4j.TextDocumentClientCapabilities;
import org.junit.Test;
import org.netbeans.junit.NbTestCase;
import org.netbeans.modules.java.lsp.server.Utils;

/**
 * The {@link NbCodeClientCapabilities#get} method must be ready to serve any LSP client,
 * not only the NetBeans VS Code extension or other NetBeans aware clients.
 * A client that sends no {@code initializationOptions}, or options without the
 * {@code nbcodeCapabilities} element, gets the default capabilities.
 */
public class NbCodeClientCapabilitiesTest extends NbTestCase {

    public NbCodeClientCapabilitiesTest(String name) {
        super(name);
    }

    @Test
    public void testNoInitializeParams() {
        final NbCodeClientCapabilities caps = NbCodeClientCapabilities.get(null);
        assertNotNull("Always getting the defaults", caps);
        assertDefaults(caps);
        assertNotNull("Official capabilities are never null", caps.getClientCapabilities());
    }

    @Test
    public void testNoInitializationOptions() {
        NbCodeClientCapabilities caps = NbCodeClientCapabilities.get(new InitializeParams());

        assertDefaults(caps);
        assertNotNull("Official capabilities are never null", caps.getClientCapabilities());
    }

    @Test
    public void testEmptyInitializationOptions() {
        InitializeParams init = new InitializeParams();
        init.setInitializationOptions(new JsonObject());

        assertDefaults(NbCodeClientCapabilities.get(init));
    }

    @Test
    public void testInitializationOptionsOfAnotherClient() {
        InitializeParams init = new InitializeParams();
        init.setInitializationOptions(JsonParser.parseString("""
            { "settings": { "java": { "format": { "enabled": true } } }, "extendedClientCapabilities": { "progressReportProvider": true } }
            """
        ));

        assertDefaults(NbCodeClientCapabilities.get(init));
    }

    @Test
    public void testInitializationOptionsNotJson() {
        InitializeParams init = new InitializeParams();
        init.setInitializationOptions(Collections.singletonMap("nbcodeCapabilities", Collections.singletonMap("statusBarMessageSupport", true)));

        // lsp4j always delivers JSON options; anything else is ignored, not parsed
        assertDefaults(NbCodeClientCapabilities.get(init));
    }

    @Test
    public void testNbCodeCapabilitiesNull() {
        InitializeParams init = new InitializeParams();
        init.setInitializationOptions(JsonParser.parseString("""
            { "nbcodeCapabilities": null }
            """
        ));

        assertDefaults(NbCodeClientCapabilities.get(init));
    }

    @Test
    public void testOfficialCapabilitiesKept() {
        InitializeParams init = new InitializeParams();
        init.setInitializationOptions(new JsonObject());
        ClientCapabilities official = new ClientCapabilities();
        official.setTextDocument(new TextDocumentClientCapabilities());
        init.setCapabilities(official);

        NbCodeClientCapabilities caps = NbCodeClientCapabilities.get(init);

        assertDefaults(caps);
        assertSame(official, caps.getClientCapabilities());
    }

    @Test
    public void testNbCodeCapabilitiesHonoured() {
        InitializeParams init = new InitializeParams();
        init.setInitializationOptions(JsonParser.parseString("""
            { "nbcodeCapabilities": { "statusBarMessageSupport": true, "wantsJavaSupport": false, "commandPrefix": "my" } }
            """
        ));

        NbCodeClientCapabilities caps = NbCodeClientCapabilities.get(init);

        assertNotNull(caps);
        assertTrue(caps.hasStatusBarMessageSupport());
        assertFalse(caps.hasTestResultsSupport());
        assertFalse(caps.wantsJavaSupport());
        assertTrue(caps.wantsGroovySupport());
        assertEquals("my", caps.getCommandPrefix());
        assertNotNull(caps.getClientCapabilities());
    }

    private static void assertDefaults(NbCodeClientCapabilities caps) {
        assertNotNull("A plain LSP client gets the default capabilities", caps);
        assertFalse(caps.hasStatusBarMessageSupport());
        assertFalse(caps.hasTestResultsSupport());
        assertFalse(caps.hasShowHtmlPageSupport());
        assertTrue(caps.wantsJavaSupport());
        assertFalse("By default groovy is off", caps.wantsGroovySupport());
        assertEquals(Utils.DEFAULT_COMMAND_PREFIX, caps.getCommandPrefix());
        assertEquals("netbeans.", caps.getConfigurationPrefix());
        assertEquals("java+.", caps.getAltConfigurationPrefix());
        assertNotNull(caps.getClientCapabilities());
    }
}
