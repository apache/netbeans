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

public class HtmlUtilsTest extends TestCase {

    public void testEscapesHtmlTextAndAttributes() {
        assertEquals("&lt;a href=&quot;x&amp;y&quot;&gt;", HtmlUtils.escapeHtml("<a href=\"x&y\">"));
        assertEquals("", HtmlUtils.escapeHtml(null));
    }

    public void testPreservesUnicodeAndLineBreaks() {
        assertEquals("Café\n東京 &amp; code", HtmlUtils.escapeHtml("Café\n東京 & code"));
    }

    /** A tooltip ignores html.disable: text taken for HTML is escaped, other text is kept. */
    public void testPlainTooltip() {
        assertNull(HtmlUtils.plainTooltip(null));
        assertEquals("Plain <b>text</b>", HtmlUtils.plainTooltip("Plain <b>text</b>"));
        assertEquals("<html>&lt;HTML&gt;&lt;img src=&quot;http://x&quot;&gt;<br>line</html>",
                HtmlUtils.plainTooltip("<HTML><img src=\"http://x\">\nline"));
    }

    public void testPlainComponent() {
        javax.swing.JLabel label = HtmlUtils.plain(new javax.swing.JLabel("<html><b>x</b>"));
        assertEquals(Boolean.TRUE, label.getClientProperty("html.disable"));
        assertNull("Not rendered as HTML", label.getClientProperty(javax.swing.plaf.basic.BasicHTML.propertyKey));
        label.setText("<html><i>y</i>");
        assertNull("Nor later", label.getClientProperty(javax.swing.plaf.basic.BasicHTML.propertyKey));
        javax.swing.JRadioButton button = HtmlUtils.plain(new javax.swing.JRadioButton("<html><b>x</b>"));
        assertNull(button.getClientProperty(javax.swing.plaf.basic.BasicHTML.propertyKey));
    }
}
