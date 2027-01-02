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

import javax.swing.text.Document;
import javax.swing.text.Position;
import javax.swing.text.StyledDocument;
import org.openide.text.NbDocument;

/**
 * Null-safe access to a document's end offset.
 * <p>
 * Refresh can apply diffs while a pane document is transiently invalid, and
 * {@link Document#getEndPosition()} may then return {@code null}. The fallback
 * keeps the same meaning as the end Position of an
 * {@link javax.swing.text.AbstractDocument}, whose offset is
 * {@code getLength() + 1}.
 */
public final class DocumentEnd {

    private DocumentEnd() {
    }

    /**
     * Offset of the document's end Position, or {@code getLength() + 1} when
     * the end Position is not available.
     */
    public static int endOffset(Document doc) {
        Position end = doc.getEndPosition();
        return end != null ? end.getOffset() : doc.getLength() + 1;
    }

    /**
     * Zero-based index of the line that holds the document's end offset.
     */
    public static int lastLineIndex(StyledDocument doc) {
        return NbDocument.findLineNumber(doc, endOffset(doc));
    }
}
