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
package org.netbeans.modules.acp.ui;

import junit.framework.TestCase;

public class AcpMarkdownRendererTest extends TestCase {

    public void testLinksFileReferencesInText() {
        String html = AcpMarkdownRenderer.renderToHtml("**(Low)** src/a_b/McpHttpServer.java:320-321 casts <x> & more");
        assertTrue(html, html.contains("<strong>(Low)</strong> <a class=\"file-link\" href=\"acp-nav:src/a_b/McpHttpServer.java:320\">"
                + "src/a_b/McpHttpServer.java:320-321</a> casts &lt;x&gt; &amp; more"));
    }

    public void testLinksFileReferencesInInlineCode() {
        String html = AcpMarkdownRenderer.renderToHtml("See `AcpAgentConfigPanel.java:335` and `split(\"\\\\s+\")`.");
        assertTrue(html, html.contains("<code><a class=\"file-link\" href=\"acp-nav:AcpAgentConfigPanel.java:335\">"
                + "AcpAgentConfigPanel.java:335</a></code>"));
        assertTrue(html, html.contains("<code>split(&quot;\\\\s+&quot;)</code>"));
    }

    public void testLeavesCodeBlocksAndExplicitLinksAlone() {
        String html = AcpMarkdownRenderer.renderToHtml("```\nFoo.java:12\n```\n\n[Bar.java:3](https://example.org/Bar.java)");
        assertFalse(html, html.contains("acp-nav:"));
        assertTrue(html, html.contains("<a href=\"https://example.org/Bar.java\">Bar.java:3</a>"));
    }

    public void testStillSuppressesNavLinksWrittenByTheAgent() {
        String html = AcpMarkdownRenderer.renderToHtml("[docs](acp-nav:/etc/passwd)");
        assertFalse(html, html.contains("href=\"acp-nav:"));
    }
}
