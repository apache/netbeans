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

import com.vladsch.flexmark.ast.AutoLink;
import com.vladsch.flexmark.ast.Code;
import com.vladsch.flexmark.ast.Image;
import com.vladsch.flexmark.ast.ImageRef;
import com.vladsch.flexmark.ast.Link;
import com.vladsch.flexmark.ast.LinkRef;
import com.vladsch.flexmark.ast.MailLink;
import com.vladsch.flexmark.ast.Text;
import com.vladsch.flexmark.ext.gfm.tasklist.TaskListExtension;
import com.vladsch.flexmark.ext.tables.TablesExtension;
import com.vladsch.flexmark.html.HtmlRenderer;
import com.vladsch.flexmark.html.HtmlWriter;
import com.vladsch.flexmark.html.renderer.NodeRenderer;
import com.vladsch.flexmark.html.renderer.NodeRendererContext;
import com.vladsch.flexmark.html.renderer.NodeRenderingHandler;
import com.vladsch.flexmark.parser.Parser;
import com.vladsch.flexmark.util.ast.Node;
import com.vladsch.flexmark.util.data.MutableDataSet;
import com.vladsch.flexmark.util.sequence.Escaping;
import java.util.List;
import java.util.Set;

public final class AcpMarkdownRenderer {

    private static final Parser PARSER;
    private static final HtmlRenderer RENDERER;

    static {
        MutableDataSet options = new MutableDataSet();
        options.set(Parser.EXTENSIONS, List.of(
                TablesExtension.create(),
                TaskListExtension.create()));
        options.set(HtmlRenderer.SOFT_BREAK, "<br/>\n");
        options.set(HtmlRenderer.ESCAPE_HTML, true);
        options.set(HtmlRenderer.SUPPRESSED_LINKS, "(?i)(?:javascript|acp-diff|acp-nav):.*");
        PARSER = Parser.builder(options).build();
        RENDERER = HtmlRenderer.builder(options)
                .nodeRendererFactory(dataHolder -> new FileReferenceRenderer())
                .build();
    }

    private AcpMarkdownRenderer() {
    }

    /**
     * Converts markdown text to an HTML fragment suitable for embedding
     * in the chat display. Raw HTML in the Markdown is escaped, and file
     * references such as {@code src/Foo.java:12} outside fenced code blocks
     * become {@code acp-nav:} links.
     */
    public static String renderToHtml(String markdown) {
        if (markdown == null || markdown.isEmpty()) {
            return "";
        }
        Node document = PARSER.parse(markdown);
        return RENDERER.render(document).trim();
    }

    /**
     * Renders text and inline code like the core renderer, but links the file
     * references they contain. The link text is always the reference itself, so
     * a link cannot pretend to lead somewhere else.
     */
    private static final class FileReferenceRenderer implements NodeRenderer {

        @Override
        public Set<NodeRenderingHandler<?>> getNodeRenderingHandlers() {
            return Set.of(
                    new NodeRenderingHandler<>(Text.class, FileReferenceRenderer::renderText),
                    new NodeRenderingHandler<>(Code.class, FileReferenceRenderer::renderCode));
        }

        private static void renderText(Text node, NodeRendererContext context, HtmlWriter html) {
            String text = node.getChars().unescape();
            List<AcpFileReferences.Reference> references = isInLink(node) ? List.of() : AcpFileReferences.find(text);
            if (references.isEmpty()) {
                context.delegateRender();
            } else {
                appendLinked(html, text, references);
            }
        }

        private static void renderCode(Code node, NodeRendererContext context, HtmlWriter html) {
            String text = Escaping.collapseWhitespace(node.getText(), true);
            List<AcpFileReferences.Reference> references = isInLink(node) ? List.of() : AcpFileReferences.find(text);
            if (references.isEmpty()) {
                context.delegateRender();
            } else {
                html.withAttr().tag("code"); // NOI18N
                appendLinked(html, text, references);
                html.tag("/code"); // NOI18N
            }
        }

        private static boolean isInLink(Node node) {
            return node.getAncestorOfType(Link.class, LinkRef.class, AutoLink.class, MailLink.class,
                    Image.class, ImageRef.class) != null;
        }

        private static void appendLinked(HtmlWriter html, String text, List<AcpFileReferences.Reference> references) {
            int position = 0;
            for (AcpFileReferences.Reference reference : references) {
                html.text(text.substring(position, reference.start()));
                html.attr("class", "file-link").attr("href", reference.navUrl()).withAttr().tag("a"); // NOI18N
                html.text(text.substring(reference.start(), reference.end()));
                html.tag("/a"); // NOI18N
                position = reference.end();
            }
            html.text(text.substring(position));
        }
    }
}
