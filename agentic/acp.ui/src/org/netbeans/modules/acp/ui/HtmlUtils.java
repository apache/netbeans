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

import javax.swing.JComponent;
import javax.swing.plaf.basic.BasicHTML;

/**
 * Text from an agent shown in Swing: a label, button or tooltip whose text
 * starts with {@code <html>} is rendered as HTML, which can load remote
 * images and lay out misleading content.
 */
public final class HtmlUtils {

    private HtmlUtils() {
    }

    public static String escapeHtml(String text) {
        if (text == null) {
            return "";
        }
        return text.replace("&", "&amp;").replace("<", "&lt;")
                .replace(">", "&gt;").replace("\"", "&quot;");
    }

    /**
     * Makes the component show its text as is, even if it starts with
     * {@code <html>}: a label or button given its text in its constructor
     * already holds the HTML view, which is dropped.
     */
    public static <T extends JComponent> T plain(T component) {
        component.putClientProperty("html.disable", Boolean.TRUE); // NOI18N
        component.putClientProperty(BasicHTML.propertyKey, null);
        return component;
    }

    /**
     * A tooltip showing the text as is: unlike a label, a tooltip ignores
     * {@code html.disable}, so text that would be taken for HTML is escaped.
     *
     * @return the tooltip, or {@code null} for {@code null}
     */
    public static String plainTooltip(String text) {
        if (text == null || !BasicHTML.isHTMLString(text)) {
            return text;
        }
        return "<html>" + escapeHtml(text).replace("\n", "<br>") + "</html>"; // NOI18N
    }
}
