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

import java.io.IOException;
import java.io.StringReader;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.text.BadLocationException;
import javax.swing.text.StyledDocument;
import org.openide.cookies.EditorCookie;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;
import org.openide.loaders.DataObject;
import org.openide.loaders.DataObjectNotFoundException;

/**
 * Gives agent file operations a view of documents loaded in the IDE, whose
 * text can differ from the file on disk. Documents that are not loaded are
 * never opened.
 */
final class AcpOpenDocuments {

    private AcpOpenDocuments() {
    }

    /**
     * Reads lines from the loaded document of a file.
     *
     * @return the requested lines, or {@code null} if no document is loaded
     */
    static String read(Path file, int start, Integer limit) throws IOException {
        StyledDocument document = loadedDocument(editor(file));
        if (document == null) {
            return null;
        }
        AtomicReference<String> text = new AtomicReference<>();
        AtomicReference<BadLocationException> failure = new AtomicReference<>();
        document.render(() -> {
            try {
                text.set(document.getText(0, document.getLength()));
            } catch (BadLocationException ex) {
                failure.set(ex);
            }
        });
        if (failure.get() != null) {
            throw new IOException(failure.get());
        }
        return AcpWorkspaceFiles.read(new StringReader(text.get()), start, limit);
    }

    /** Returns whether the file has a loaded document with unsaved changes. */
    static boolean isModified(Path file) {
        EditorCookie editor = editor(file);
        return loadedDocument(editor) != null && editor.isModified();
    }

    private static StyledDocument loadedDocument(EditorCookie editor) {
        // getDocument() does not load the document, unlike openDocument().
        return editor != null ? editor.getDocument() : null;
    }

    private static EditorCookie editor(Path file) {
        FileObject fo = FileUtil.toFileObject(FileUtil.normalizeFile(file.toFile()));
        if (fo == null || !fo.isData()) {
            return null;
        }
        try {
            return DataObject.find(fo).getLookup().lookup(EditorCookie.class);
        } catch (DataObjectNotFoundException ex) {
            return null;
        }
    }
}
