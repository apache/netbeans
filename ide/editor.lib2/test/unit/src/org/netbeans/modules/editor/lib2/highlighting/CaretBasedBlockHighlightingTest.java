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

package org.netbeans.modules.editor.lib2.highlighting;

import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import javax.swing.JEditorPane;
import javax.swing.SwingUtilities;
import javax.swing.event.DocumentListener;
import javax.swing.event.UndoableEditListener;
import javax.swing.text.AttributeSet;
import javax.swing.text.BadLocationException;
import javax.swing.text.DefaultCaret;
import javax.swing.text.Document;
import javax.swing.text.Element;
import javax.swing.text.JTextComponent;
import javax.swing.text.PlainDocument;
import javax.swing.text.Position;
import javax.swing.text.Segment;
import org.netbeans.junit.NbTestCase;
import org.netbeans.modules.editor.lib2.highlighting.CaretBasedBlockHighlighting.CaretRowHighlighting;
import org.netbeans.modules.editor.lib2.highlighting.CaretBasedBlockHighlighting.TextSelectionHighlighting;
import org.netbeans.spi.editor.highlighting.HighlightsSequence;

/**
 * Caret-row / selection highlighting robustness.
 */
public class CaretBasedBlockHighlightingTest extends NbTestCase {

    public CaretBasedBlockHighlightingTest(String name) {
        super(name);
    }

    public void testCaretRowWithNonAbstractDocument() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            try {
                PlainDocument plainDoc = new PlainDocument();
                plainDoc.insertString(0, "hello", null);
                JEditorPane pane = createPane();
                pane.setDocument(new DelegatingDocument(plainDoc));
                pane.setCaret(new FixedOffsetCaret(2));

                CaretRowHighlighting highlighting = new CaretRowHighlighting(pane);
                HighlightsSequence hs = highlighting.getHighlights(0, plainDoc.getLength() + 1);
                assertTrue("Caret row highlighted for non-AbstractDocument", hs.moveNext());
                assertEquals(0, hs.getStartOffset());
                assertEquals(6, hs.getEndOffset());
            } catch (BadLocationException ex) {
                throw new RuntimeException(ex);
            }
        });
    }

    public void testCaretRowSkipsInvalidOffsetWithoutWarning() throws Exception {
        final boolean[] hadWarning = { false };
        SwingUtilities.invokeAndWait(() -> {
            Logger log = Logger.getLogger(CaretBasedBlockHighlighting.class.getName());
            Handler handler = warningHandler(hadWarning);
            log.addHandler(handler);
            try {
                JEditorPane pane = createPane();
                Document doc = pane.getDocument();
                doc.insertString(0, "hello", null);
                pane.setCaret(new FixedOffsetCaret(5000));

                CaretRowHighlighting highlighting = new CaretRowHighlighting(pane);
                HighlightsSequence hs = highlighting.getHighlights(0, doc.getLength());
                assertFalse("No caret-row highlights for invalid caret offset", hs.moveNext());
            } catch (BadLocationException ex) {
                throw new RuntimeException(ex);
            } finally {
                log.removeHandler(handler);
            }
        });
        assertFalse("Invalid caret offset must not log WARNING", hadWarning[0]);
    }

    public void testTextSelectionSkipsOutOfDocumentSelectionWithoutWarning() throws Exception {
        final boolean[] hadWarning = { false };
        SwingUtilities.invokeAndWait(() -> {
            Logger log = Logger.getLogger(CaretBasedBlockHighlighting.class.getName());
            Handler handler = warningHandler(hadWarning);
            log.addHandler(handler);
            try {
                JEditorPane pane = createPane();
                Document doc = pane.getDocument();
                doc.insertString(0, "hello", null);
                pane.setCaret(new FixedOffsetCaret(100, 200));

                TextSelectionHighlighting highlighting = new TextSelectionHighlighting(pane);
                HighlightsSequence hs = highlighting.getHighlights(0, doc.getLength());
                assertFalse("No selection highlights for out-of-document selection", hs.moveNext());
            } catch (BadLocationException ex) {
                throw new RuntimeException(ex);
            } finally {
                log.removeHandler(handler);
            }
        });
        assertFalse("Out-of-document selection must not log WARNING", hadWarning[0]);
    }

    public void testTextSelectionClampedToDocumentEnd() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            try {
                JEditorPane pane = createPane();
                Document doc = pane.getDocument();
                doc.insertString(0, "hello", null);
                pane.setCaret(new FixedOffsetCaret(3, 200));

                TextSelectionHighlighting highlighting = new TextSelectionHighlighting(pane);
                HighlightsSequence hs = highlighting.getHighlights(0, doc.getLength());
                assertTrue("Selection with one end past document end is highlighted", hs.moveNext());
                assertEquals(3, hs.getStartOffset());
                assertEquals(5, hs.getEndOffset());
                assertFalse(hs.moveNext());
            } catch (BadLocationException ex) {
                throw new RuntimeException(ex);
            }
        });
    }

    public void testDocumentSwapRebindsAndRecomputesHighlights() throws Exception {
        final CaretRowHighlighting[] highlighting = { null };
        final Document[] shortDoc = { null };
        final int[] changeEvents = { 0 };
        SwingUtilities.invokeAndWait(() -> {
            try {
                JEditorPane pane = createPane();
                Document longDoc = pane.getDocument();
                longDoc.insertString(0, "abcdefgh\nijklmnop", null);
                // Offset valid in both documents but on a different row in each
                pane.setCaret(new FixedOffsetCaret(3));

                highlighting[0] = new CaretRowHighlighting(pane);
                highlighting[0].addHighlightsChangeListener(evt -> changeEvents[0]++);
                HighlightsSequence hs = highlighting[0].getHighlights(0, longDoc.getLength() + 1);
                assertTrue(hs.moveNext());
                assertEquals("First row of the long document", 0, hs.getStartOffset());
                assertEquals(9, hs.getEndOffset());

                shortDoc[0] = new PlainDocument();
                shortDoc[0].insertString(0, "xy\nz", null);
                changeEvents[0] = 0;
                pane.setDocument(shortDoc[0]);

                assertTrue("Listeners notified that old highlights are gone", changeEvents[0] > 0);
                hs = highlighting[0].getHighlights(0, Integer.MAX_VALUE);
                assertFalse("No highlights of the previous document right after the swap", hs.moveNext());
                changeEvents[0] = 0;
            } catch (BadLocationException ex) {
                throw new RuntimeException(ex);
            }
        });
        // Let the deferred recomputation run
        SwingUtilities.invokeAndWait(() -> {});
        SwingUtilities.invokeAndWait(() -> {
            assertTrue("Listeners moved to the new highlights bag", changeEvents[0] > 0);
            HighlightsSequence hs = highlighting[0].getHighlights(0, Integer.MAX_VALUE);
            assertTrue("Caret row recomputed for the new document", hs.moveNext());
            assertEquals("Last row of the new document", 3, hs.getStartOffset());
            assertEquals(5, hs.getEndOffset());
            assertFalse(hs.moveNext());
        });
    }

    public void testDocumentSwapWithInvalidCaretDoesNotWarn() throws Exception {
        final boolean[] hadWarning = { false };
        Logger log = Logger.getLogger(CaretBasedBlockHighlighting.class.getName());
        Handler handler = warningHandler(hadWarning);
        log.addHandler(handler);
        try {
            SwingUtilities.invokeAndWait(() -> {
                try {
                    JEditorPane pane = createPane();
                    Document longDoc = pane.getDocument();
                    longDoc.insertString(0, "abcdefghijklmnopqrstuvwxyz", null);
                    pane.setCaret(new FixedOffsetCaret(5000));

                    CaretRowHighlighting highlighting = new CaretRowHighlighting(pane);
                    // Force init so the document property listener is registered
                    highlighting.getHighlights(0, longDoc.getLength());

                    PlainDocument shortDoc = new PlainDocument();
                    shortDoc.insertString(0, "ab", null);
                    pane.setDocument(shortDoc);
                } catch (BadLocationException ex) {
                    throw new RuntimeException(ex);
                }
            });
            SwingUtilities.invokeAndWait(() -> {});
        } finally {
            log.removeHandler(handler);
        }
        assertFalse("Document swap with invalid caret must not log WARNING", hadWarning[0]);
    }

    static Handler warningHandler(final boolean[] hadWarning) {
        return new Handler() {
            @Override
            public void publish(LogRecord record) {
                if (record.getLevel().intValue() >= Level.WARNING.intValue()) {
                    hadWarning[0] = true;
                }
            }
            @Override public void flush() {}
            @Override public void close() {}
        };
    }

    /**
     * Creates a pane whose highlighting attributes come from UIManager
     * instead of FontColorSettings (not available in this test environment).
     */
    static JEditorPane createPane() {
        JEditorPane pane = new JEditorPane("text/plain", "");
        pane.putClientProperty("AsTextField", Boolean.TRUE);
        return pane;
    }

    /**
     * Caret that reports fixed offsets and skips DefaultCaret document binding.
     */
    static final class FixedOffsetCaret extends DefaultCaret {
        private final int dot;
        private final int mark;

        FixedOffsetCaret(int offset) {
            this(offset, offset);
        }

        FixedOffsetCaret(int dot, int mark) {
            this.dot = dot;
            this.mark = mark;
        }

        @Override
        public void install(JTextComponent c) {
            // Intentionally skip DefaultCaret.install to keep fixed offsets
        }

        @Override
        public void deinstall(JTextComponent c) {
        }

        @Override
        public int getDot() {
            return dot;
        }

        @Override
        public int getMark() {
            return mark;
        }
    }

    /**
     * Document that is not an AbstractDocument.
     */
    static final class DelegatingDocument implements Document {
        private final Document delegate;

        DelegatingDocument(Document delegate) {
            this.delegate = delegate;
        }

        @Override public int getLength() { return delegate.getLength(); }
        @Override public void addDocumentListener(DocumentListener l) { delegate.addDocumentListener(l); }
        @Override public void removeDocumentListener(DocumentListener l) { delegate.removeDocumentListener(l); }
        @Override public void addUndoableEditListener(UndoableEditListener l) { delegate.addUndoableEditListener(l); }
        @Override public void removeUndoableEditListener(UndoableEditListener l) { delegate.removeUndoableEditListener(l); }
        @Override public Object getProperty(Object key) { return delegate.getProperty(key); }
        @Override public void putProperty(Object key, Object value) { delegate.putProperty(key, value); }
        @Override public void remove(int offs, int len) throws BadLocationException { delegate.remove(offs, len); }
        @Override public void insertString(int offset, String str, AttributeSet a) throws BadLocationException { delegate.insertString(offset, str, a); }
        @Override public String getText(int offset, int length) throws BadLocationException { return delegate.getText(offset, length); }
        @Override public void getText(int offset, int length, Segment txt) throws BadLocationException { delegate.getText(offset, length, txt); }
        @Override public Position getStartPosition() { return delegate.getStartPosition(); }
        @Override public Position getEndPosition() { return delegate.getEndPosition(); }
        @Override public Position createPosition(int offs) throws BadLocationException { return delegate.createPosition(offs); }
        @Override public Element[] getRootElements() { return delegate.getRootElements(); }
        @Override public Element getDefaultRootElement() { return delegate.getDefaultRootElement(); }
        @Override public void render(Runnable r) { delegate.render(r); }
    }
}
