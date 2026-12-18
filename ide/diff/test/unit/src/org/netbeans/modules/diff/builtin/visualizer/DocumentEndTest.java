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
package org.netbeans.modules.diff.builtin.visualizer;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import javax.swing.text.BadLocationException;
import javax.swing.text.DefaultStyledDocument;
import javax.swing.text.StyledDocument;
import org.netbeans.junit.NbTestCase;

/**
 * Checks that {@link DocumentEnd} gives the same results whether or not the
 * document's end Position is available.
 */
public class DocumentEndTest extends NbTestCase {

    private static final String[] TEXTS = {"", "a", "a\n", "a\nb", "a\nb\n", "\n\n\n"}; // NOI18N

    public DocumentEndTest(String name) {
        super(name);
    }

    public void testNullEndPositionMatchesRealEndOffset() throws Exception {
        for (String text : TEXTS) {
            StyledDocument normal = createDocument(text, false);
            StyledDocument nullEnd = createDocument(text, true);
            assertNull(nullEnd.getEndPosition());
            assertEquals("endOffset for \"" + text + "\"", // NOI18N
                    normal.getEndPosition().getOffset(), DocumentEnd.endOffset(nullEnd));
            assertEquals("endOffset for \"" + text + "\"", // NOI18N
                    normal.getEndPosition().getOffset(), DocumentEnd.endOffset(normal));
        }
    }

    public void testNullEndPositionMatchesRealLastLineIndex() throws Exception {
        for (String text : TEXTS) {
            StyledDocument normal = createDocument(text, false);
            StyledDocument nullEnd = createDocument(text, true);
            assertEquals("lastLineIndex for \"" + text + "\"", // NOI18N
                    DocumentEnd.lastLineIndex(normal), DocumentEnd.lastLineIndex(nullEnd));
        }
    }

    public void testEndOffsetIsValidInsertPointAfterDecrement() throws Exception {
        // addEmptyLines inserts at endOffset - 1 past the last line; that must
        // stay a valid offset even for an empty document with no end Position.
        StyledDocument nullEnd = createDocument("", true); // NOI18N
        nullEnd.insertString(DocumentEnd.endOffset(nullEnd) - 1, "\n", null); // NOI18N
        assertEquals("\n", nullEnd.getText(0, nullEnd.getLength())); // NOI18N

        StyledDocument text = createDocument("ab", true); // NOI18N
        text.insertString(DocumentEnd.endOffset(text) - 1, "\n", null); // NOI18N
        assertEquals("ab\n", text.getText(0, text.getLength())); // NOI18N
    }

    private static StyledDocument createDocument(String text, boolean nullEnd) throws BadLocationException {
        DefaultStyledDocument doc = new DefaultStyledDocument();
        doc.insertString(0, text, null);
        if (!nullEnd) {
            return doc;
        }
        // AbstractDocument.getEndPosition() is final: wrap the document in a
        // proxy that reports no end Position and delegates everything else.
        InvocationHandler handler = (proxy, method, args) -> {
            if ("getEndPosition".equals(method.getName()) && method.getParameterCount() == 0) { // NOI18N
                return null;
            }
            try {
                return method.invoke(doc, args);
            } catch (InvocationTargetException e) {
                throw e.getCause();
            }
        };
        return (StyledDocument) Proxy.newProxyInstance(
                DocumentEndTest.class.getClassLoader(), new Class<?>[] {StyledDocument.class}, handler);
    }
}
