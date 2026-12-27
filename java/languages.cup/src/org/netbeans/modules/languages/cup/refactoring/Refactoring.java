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
package org.netbeans.modules.languages.cup.refactoring;

import java.io.CharConversionException;
import java.io.IOException;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.swing.text.BadLocationException;
import javax.swing.text.Position;
import javax.swing.text.StyledDocument;
import org.netbeans.api.editor.document.LineDocument;
import org.netbeans.api.editor.document.LineDocumentUtils;
import org.netbeans.modules.csl.api.OffsetRange;
import org.netbeans.modules.languages.cup.CupLanguage;
import org.netbeans.modules.languages.cup.parsing.CupParserResult;
import org.netbeans.modules.parsing.api.Snapshot;
import org.netbeans.modules.parsing.api.Source;
import org.netbeans.modules.refactoring.api.AbstractRefactoring;
import org.netbeans.modules.refactoring.api.Problem;
import org.netbeans.modules.refactoring.api.WhereUsedQuery;
import org.netbeans.modules.refactoring.spi.RefactoringElementsBag;
import org.netbeans.modules.refactoring.spi.RefactoringPlugin;
import org.netbeans.modules.refactoring.spi.RefactoringPluginFactory;
import org.netbeans.modules.refactoring.spi.SimpleRefactoringElementImplementation;
import org.openide.cookies.EditorCookie;
import org.openide.filesystems.FileObject;
import org.openide.text.CloneableEditorSupport;
import org.openide.text.PositionBounds;
import org.openide.util.Exceptions;
import org.openide.util.Lookup;
import org.openide.xml.XMLUtil;
import org.openide.util.lookup.ServiceProvider;

/**
 *
 * @author lahvac
 */
public class Refactoring {

    private static final class WhereUsedRefactoringPlugin implements RefactoringPlugin {

        private final WhereUsedQuery query;
        private final SymbolInformation symbolInformation;
        private final AtomicBoolean cancel = new AtomicBoolean();

        public WhereUsedRefactoringPlugin(WhereUsedQuery query, SymbolInformation symbolInformation) {
            this.query = query;
            this.symbolInformation = symbolInformation;
        }

        @Override
        public Problem preCheck() {
            return null;
        }

        @Override
        public Problem checkParameters() {
            return null;
        }

        @Override
        public Problem fastCheckParameters() {
            return null;
        }

        @Override
        public void cancelRequest() {
            cancel.set(true);
        }

        @Override
        public Problem prepare(RefactoringElementsBag refactoringElements) {
            String name = this.symbolInformation.name();
            FileObject sourceFO = this.symbolInformation.sourceFile();

            if (! CupLanguage.MIME_TYPE.equals(sourceFO.getMIMEType())) {
                return null;
            }

            Snapshot snapshot = Source.create(sourceFO).createSnapshot();
            CupParserResult result = new CupParserResult(snapshot);
            result.runParser();

            for (OffsetRange or : result.getTermOccurrencesByName().getOrDefault(name, Set.of())) {
                try {
                    CloneableEditorSupport es = sourceFO.getLookup().lookup(CloneableEditorSupport.class);
                    EditorCookie ec = sourceFO.getLookup().lookup(EditorCookie.class);
                    StyledDocument doc = ec.openDocument();
                    LineDocument ldoc = (LineDocument) doc;

                    int rowStart = LineDocumentUtils.getLineStartOffset(ldoc, or.getStart());
                    int rowEnd = LineDocumentUtils.getLineEndOffset(ldoc, or.getEnd());

                    PositionBounds bounds = new PositionBounds(
                            es.createPositionRef(or.getStart(), Position.Bias.Forward),
                            es.createPositionRef(or.getEnd(), Position.Bias.Forward)
                    );

                    String lineText = doc.getText(rowStart, rowEnd - rowStart);
                    String annotatedLine
                            = escapeHTML(lineText.substring(0, or.getStart() - rowStart))
                            + "<strong>"
                            + escapeHTML(lineText.substring(or.getStart() - rowStart, or.getEnd() - rowStart))
                            + "</strong>"
                            + escapeHTML(lineText.substring(or.getEnd() - rowStart));
                    refactoringElements.add(query, new CupRefactoringElementImpl(annotatedLine, sourceFO, bounds));
                } catch (BadLocationException | IOException ex) {
                    Exceptions.printStackTrace(ex);
                }
            }

            return null;
        }

    }

    //The display text is rendered as HTML, escape the source line so that
    //characters like '<' in nonterminal type parameters are not swallowed
    //as markup.
    private static String escapeHTML(String text) {
        try {
            return XMLUtil.toElementContent(text);
        } catch (CharConversionException ex) {
            //Not expected for document text, fall back to the unescaped text
            return text;
        }
    }

    @ServiceProvider(service=RefactoringPluginFactory.class)
    public static class FactoryImpl implements RefactoringPluginFactory {

        @Override
        public RefactoringPlugin createInstance(AbstractRefactoring refactoring) {
            if (refactoring instanceof WhereUsedQuery) {
                WhereUsedQuery q = (WhereUsedQuery) refactoring;
                SymbolInformation symbolInformation = q.getRefactoringSource().lookup(SymbolInformation.class);
                if (symbolInformation != null) {
                    return new WhereUsedRefactoringPlugin(q, symbolInformation);
                }
            }
            return null;
        }

    }

    public static class CupRefactoringElementImpl extends SimpleRefactoringElementImplementation {

        private final String annotatedLine;
        private final FileObject file;
        private final PositionBounds bounds;

        public CupRefactoringElementImpl(String annotatedLine, FileObject file, PositionBounds bounds) {
            this.annotatedLine = annotatedLine;
            this.file = file;
            this.bounds = bounds;
        }

        @Override
        public String getText() {
            return "Element usage";
        }

        @Override
        public String getDisplayText() {
            return annotatedLine;
        }

        @Override
        public void performChange() {
            // Currently the CupRefactoringElementImpl is only used for the
            // WhereUsedRefactoring, which is not doing changes
            throw new UnsupportedOperationException();
        }

        @Override
        public Lookup getLookup() {
            return Lookup.EMPTY;
        }

        @Override
        public FileObject getParentFile() {
            return file;
        }

        @Override
        public PositionBounds getPosition() {
            return bounds;
        }
    }
}
