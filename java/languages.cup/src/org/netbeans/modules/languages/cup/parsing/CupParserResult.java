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
package org.netbeans.modules.languages.cup.parsing;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import org.antlr.v4.runtime.BaseErrorListener;
import org.antlr.v4.runtime.CharStream;
import org.antlr.v4.runtime.CharStreams;
import org.antlr.v4.runtime.CommonTokenStream;
import org.antlr.v4.runtime.ConsoleErrorListener;
import org.antlr.v4.runtime.ParserRuleContext;
import org.antlr.v4.runtime.RecognitionException;
import org.antlr.v4.runtime.Recognizer;
import org.antlr.v4.runtime.Token;
import org.antlr.v4.runtime.tree.ErrorNode;
import org.antlr.v4.runtime.tree.ParseTreeListener;
import org.antlr.v4.runtime.tree.TerminalNode;
import org.netbeans.api.lexer.TokenHierarchy;
import org.netbeans.api.lexer.TokenSequence;
import org.netbeans.modules.csl.api.OffsetRange;
import org.netbeans.modules.csl.api.Severity;
import org.netbeans.modules.csl.spi.DefaultError;
import org.netbeans.modules.csl.spi.ParserResult;
import org.netbeans.modules.languages.cup.CupLanguage;
import org.netbeans.modules.languages.cup.CupStructureItem;
import org.netbeans.modules.languages.cup.g4.CupAntlrLexer;
import org.netbeans.modules.languages.cup.g4.CupAntlrParser;
import org.netbeans.modules.languages.cup.lexer.CupTokenId;
import org.netbeans.modules.parsing.api.Snapshot;

public class CupParserResult extends ParserResult {

    private final List<org.netbeans.modules.csl.api.Error> errors = new ArrayList<>();
    private final Set<OffsetRange> embeddedJavaCode = new TreeSet<>();
    private final Map<String,Set<OffsetRange>> termOccurrencesByName = new HashMap<>();
    private final TreeMap<OffsetRange,String> termNamesByRange = new TreeMap<>();
    private final Map<String,List<OffsetRange>> folds = new HashMap<>();
    private final List<CupStructureItem> structureItems = new ArrayList<>();

    public CupParserResult(final Snapshot snapshot) {
        super(snapshot);
    }

    public CupParserResult runParser() {
        List<OffsetRange> productions = new ArrayList<>();
        CharStream cs = CharStreams.fromString(String.valueOf(getSnapshot().getText()));
        CupAntlrLexer lexer = new CupAntlrLexer(cs);
        lexer.removeErrorListener(ConsoleErrorListener.INSTANCE);
        CommonTokenStream tokens = new CommonTokenStream(lexer);
        CupAntlrParser parser = new CupAntlrParser(tokens);
        parser.removeErrorListener(ConsoleErrorListener.INSTANCE);
        parser.addErrorListener(new ANTLRErrorListener());
        parser.addParseListener(new ParseTreeListener() {

            @Override
            public void visitTerminal(TerminalNode tn) {
            }

            @Override
            public void visitErrorNode(ErrorNode en) {
            }

            @Override
            public void enterEveryRule(ParserRuleContext prc) {
            }

            @Override
            public void exitEveryRule(ParserRuleContext prc) {
                switch(prc.getRuleIndex()) {
                    case CupAntlrParser.RULE_newTermId,
                            CupAntlrParser.RULE_newNonTermId,
                            CupAntlrParser.RULE_ntId,
                            CupAntlrParser.RULE_symbolId -> {
                        OffsetRange range = rangeOf(prc);
                        if(range != null) {
                            String name = prc.getText();
                            termNamesByRange.put(range, name);
                            termOccurrencesByName
                                    .computeIfAbsent(name, n -> new HashSet<>())
                                    .add(range);
                        }
                    }
                    case CupAntlrParser.RULE_rhsList -> {
                        //An empty right hand side is legal. Under error recovery
                        //ANTLR may also leave the stop token null or before the
                        //start token; such an inverted range would make the fold
                        //manager throw an IllegalArgumentException.
                        OffsetRange range = rangeOf(prc);
                        if(range != null) {
                            productions.add(range);
                        }
                    }
                    case CupAntlrParser.RULE_production -> {
                        CupAntlrParser.NtIdContext ntId = prc.getChild(CupAntlrParser.NtIdContext.class, 0);
                        OffsetRange range = rangeOf(prc);
                        if(ntId != null && range != null) {
                            structureItems.add(new CupStructureItem.ProductionStructureItem(
                                    ntId.getText(),
                                    getSnapshot().getSource().getFileObject(),
                                    range.getStart(),
                                    range.getEnd()
                            ));
                        }
                    }
                }
            }
        });
        parser.javaCupSpec();

        final TokenHierarchy<?> th = getSnapshot().getTokenHierarchy();
        TokenSequence<CupTokenId> ts = th.tokenSequence(CupLanguage.getLexerLanguageInstance());

        while (ts.moveNext()) {
            CupTokenId tokenId = ts.token().id();
            if (tokenId.equals(CupTokenId.CODE_STRING)) {
                embeddedJavaCode.add(new OffsetRange(ts.offset(), ts.offset() + ts.token().length()));
            }
        }

        folds.put("codeblocks", Collections.unmodifiableList(new ArrayList<>(embeddedJavaCode)));
        folds.put("othercodeblocks", Collections.unmodifiableList(new ArrayList<>(productions)));

        return this;
    }

    /**
     * Returns the source range covered by the rule context, or null if the
     * context did not consume any token. When a rule exits without consuming
     * anything, e.g. after a failed semantic predicate under error recovery,
     * ANTLR leaves the stop token null or before the start token.
     */
    private static OffsetRange rangeOf(ParserRuleContext prc) {
        if(prc.getStop() == null) {
            return null;
        }
        int start = prc.getStart().getStartIndex();
        int end = prc.getStop().getStopIndex() + 1;
        return end > start ? new OffsetRange(start, end) : null;
    }

    public Set<OffsetRange> getEmbeddedJavaCodeOffsets() {
        return Collections.unmodifiableSet(embeddedJavaCode);
    }

    public Map<String, Set<OffsetRange>> getTermOccurrencesByName() {
        return Collections.unmodifiableMap(termOccurrencesByName);
    }

    public NavigableMap<OffsetRange, String> getTermNamesByRange() {
        return Collections.unmodifiableNavigableMap(termNamesByRange);
    }

    public Map<String, List<OffsetRange>> getFolds() {
        return Collections.unmodifiableMap(folds);
    }

    public List<CupStructureItem> getStructureItems() {
        return Collections.unmodifiableList(structureItems);
    }

    public String findNameAtPosition(int pos) {
        // Assume the OffsetRanges don't overlap and search for the matching one:
        OffsetRange[] ors = getTermNamesByRange().keySet().toArray(OffsetRange[]::new);
        OffsetRange searchRange = new OffsetRange(pos, pos);
        int idx = Arrays.binarySearch(ors, searchRange);
        if (idx < 0) {
            // for non-matches binarySearch returns -1 * insertionPoint - 1
            // The insertion point is after the target and we need to account
            // for that
            idx = idx * -1 - 2;
        }

        OffsetRange foundRange;
        if (idx >= 0 && idx < ors.length && ors[idx].containsInclusive(pos)) {
            // We matched
            foundRange = ors[idx];
        } else if ((idx + 1) >= 0 && (idx + 1) < ors.length && ors[idx + 1].containsInclusive(pos)) {
            // At the start of a token
            foundRange = ors[idx + 1];
        } else {
            return null;
        }

        return getTermNamesByRange().get(foundRange);
    }

    @Override
    protected void invalidate() {
    }

    @Override
    public List<? extends org.netbeans.modules.csl.api.Error> getDiagnostics() {
        return Collections.unmodifiableList(errors);
    }

    private class ANTLRErrorListener extends BaseErrorListener {
        @Override
        public void syntaxError(Recognizer<?, ?> recognizer, Object offendingSymbol, int line, int charPositionInLine, String msg, RecognitionException e) {
            int errorPosition = 0;
            if (offendingSymbol instanceof Token offendingToken) {
                errorPosition = offendingToken.getStartIndex();
            }
            errors.add(new DefaultError(null, msg, null, getSnapshot().getSource().getFileObject(), errorPosition, errorPosition, Severity.ERROR));
        }
    }
}
