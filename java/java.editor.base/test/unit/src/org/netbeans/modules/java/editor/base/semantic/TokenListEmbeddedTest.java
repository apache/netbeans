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
package org.netbeans.modules.java.editor.base.semantic;

import java.io.File;
import java.util.Collection;
import java.util.EnumSet;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.swing.text.Document;
import javax.swing.text.PlainDocument;
import junit.framework.Test;
import junit.framework.TestSuite;
import org.netbeans.api.java.lexer.JavaTokenId;
import org.netbeans.api.java.source.CompilationInfo;
import org.netbeans.api.java.source.JavaSource;
import org.netbeans.api.java.source.JavaSource.Phase;
import org.netbeans.api.java.source.SourceUtilsTestUtil;
import org.netbeans.api.java.source.TestUtilities;
import org.netbeans.api.lexer.InputAttributes;
import org.netbeans.api.lexer.Language;
import org.netbeans.api.lexer.LanguagePath;
import org.netbeans.api.lexer.Token;
import org.netbeans.api.lexer.TokenId;
import org.netbeans.junit.NbTestCase;
import org.netbeans.spi.lexer.LanguageEmbedding;
import org.netbeans.spi.lexer.LanguageHierarchy;
import org.netbeans.spi.lexer.Lexer;
import org.netbeans.spi.lexer.LexerInput;
import org.netbeans.spi.lexer.LexerRestartInfo;
import org.netbeans.spi.lexer.TokenFactory;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;
import org.openide.filesystems.MIMEResolver;

/**
 * Regression test for {@link TokenList#resetToIndex(int)} in documents whose
 * top-level language is <em>not</em> Java but which contain embedded Java
 * regions (e.g. jackpot {@code .hint} files).
 *
 * <p>{@code resetToIndex} may be asked to jump back to a token index that was
 * captured in one embedded Java sequence while the token list currently points
 * at a different (shorter) embedded sequence. Jumping out of range used to leave
 * the sequence in a half-positioned state ({@code token == null}); the next
 * {@code offset()}/{@code index()} read then threw
 * {@link IllegalStateException}. Such documents are the only place the hazard is
 * reachable, so a plain {@code .java} harness can never catch it - this test
 * builds one directly.</p>
 *
 * @author mbien
 */
public class TokenListEmbeddedTest extends NbTestCase {

    /**
     * Creates a new instance of TokenListEmbeddedTest
     */
    public TokenListEmbeddedTest(String name) {
        super(name);
    }

    public static Test suite() {
        return new TestSuite(TokenListEmbeddedTest.class);
    }

    public void testResetToIndexOutOfRangeAcrossEmbeddedSequences() throws Exception {
        SourceUtilsTestUtil.prepareTest(new String[] {"org/netbeans/modules/java/editor/resources/layer.xml"}, new Object[] {
            new JavaMIMEResolver()
        });

        // Top-level language is NOT Java; the "A ... B" spans are embedded Java.
        // Region A is longer (more tokens) than region B.
        String content = "A class Foo { int bar() { return 42; } } B A x B";

        Document doc = new PlainDocument();
        doc.insertString(0, content, null);
        doc.putProperty(Language.class, TestHintLanguage.language());

        // A real CompilationInfo over content of identical length, so that
        // snapshot.getOriginalOffset() is the identity for every offset we use.
        FileObject src = prepareJavaFile(content);
        JavaSource js = JavaSource.forFileObject(src);
        assertNotNull(js);
        CompilationInfo info = SourceUtilsTestUtil.getCompilationInfo(js, Phase.PARSED);
        assertNotNull(info);
        assertNotNull(info.getSnapshot());

        TokenList tl = new TokenList(info, doc, new AtomicBoolean());

        int offsetA = content.indexOf("bar"); // inside the long region
        int offsetB = content.indexOf("x");   // inside the short region

        // Position inside region A and remember a token index captured there.
        tl.moveToOffset(offsetA);
        int idx = tl.index();
        assertTrue("expected to be positioned inside the long region", idx >= 1);

        // Move into the short region; the token list must switch sequences.
        tl.moveToOffset(offsetB);

        // Reset back to the index captured in region A. It is out of range for the
        // shorter current sequence and used to leave the sequence half-positioned
        // (token == null), so the next offset()/index() read threw.
        tl.resetToIndex(idx);

        // The out-of-range index must have simply dropped the sequence.
        assertEquals(-1, tl.offset());
        assertEquals(-1, tl.index());

        // A subsequent move must re-sync to a valid embedded sequence.
        tl.moveToOffset(offsetA);
        assertTrue("expected to re-sync into an embedded sequence", tl.offset() >= 0);
        assertNotNull(tl.currentToken());
    }

    private FileObject prepareJavaFile(String content) throws Exception {
        FileObject scratch = SourceUtilsTestUtil.makeScratchDir(this);
        FileObject cache = scratch.createFolder("cache");

        File wd = getWorkDir();
        File testSource = new File(wd, "test/Src.java");
        testSource.getParentFile().mkdirs();
        TestUtilities.copyStringToFile(testSource, content);
        FileObject fo = FileUtil.toFileObject(testSource);
        assertNotNull(fo);

        File testBuildTo = new File(wd, "test-build");
        testBuildTo.mkdirs();
        FileObject srcRoot = FileUtil.toFileObject(testSource.getParentFile());
        SourceUtilsTestUtil.prepareTest(srcRoot, FileUtil.toFileObject(testBuildTo), cache);

        return fo;
    }

    private static final class JavaMIMEResolver extends MIMEResolver {
        @Override
        public String findMIMEType(FileObject fo) {
            return "java".equals(fo.getExt()) ? "text/x-java" : null;
        }
    }

    /**
     * Minimal top-level language: {@code 'A'} opens an embedded Java region
     * that runs until the next {@code 'B'}. Everything else is plain text.
     */
    private enum TestHintLanguage implements TokenId {

        START,
        END,
        JAVA,
        TEXT;

        @Override
        public String primaryCategory() {
            return null;
        }

        private static final Language<TestHintLanguage> LANG =
                new LanguageHierarchy<TestHintLanguage>() {
                    @Override
                    protected Collection<TestHintLanguage> createTokenIds() {
                        return EnumSet.allOf(TestHintLanguage.class);
                    }

                    @Override
                    protected Map<String, Collection<TestHintLanguage>> createTokenCategories() {
                        return null;
                    }

                    @Override
                    protected Lexer<TestHintLanguage> createLexer(LexerRestartInfo<TestHintLanguage> info) {
                        return new TestHintLexer(info);
                    }

                    @Override
                    protected String mimeType() {
                        return "text/x-test-hint";
                    }

                    @Override
                    protected LanguageEmbedding<?> embedding(Token<TestHintLanguage> token,
                            LanguagePath languagePath, InputAttributes inputAttributes) {
                        if (token.id() == JAVA) {
                            // Keep regions separate (no joining) so that we get one
                            // embedded Java sequence per "A ... B" span.
                            return LanguageEmbedding.create(JavaTokenId.language(), 0, 0, false);
                        }
                        return null;
                    }
                }.language();

        public static Language<TestHintLanguage> language() {
            return LANG;
        }

        private static final class TestHintLexer implements Lexer<TestHintLanguage> {

            private final LexerInput input;
            private final TokenFactory<TestHintLanguage> tokenFactory;
            private boolean inJava;

            TestHintLexer(LexerRestartInfo<TestHintLanguage> info) {
                this.input = info.input();
                this.tokenFactory = info.tokenFactory();
            }

            @Override
            public Object state() {
                return null;
            }

            @Override
            public void release() {
            }

            @Override
            public Token<TestHintLanguage> nextToken() {
                if (inJava) {
                    int length = 0;
                    while (true) {
                        int c = input.read();
                        if (c == LexerInput.EOF) {
                            return tokenFactory.createToken(JAVA, length);
                        }
                        if (c == 'B') {
                            input.backup(1);
                            inJava = false;
                            return tokenFactory.createToken(JAVA, length);
                        }
                        length++;
                    }
                }

                int c = input.read();
                switch (c) {
                    case LexerInput.EOF -> {
                        return null;
                    }
                    case 'A' -> {
                        if (input.readLength() == 1) {
                            inJava = true;
                            return tokenFactory.createToken(START);
                        }
                        input.backup(1);
                        return tokenFactory.createToken(TEXT);
                    }
                    case 'B' -> {
                        if (input.readLength() == 1) {
                            return tokenFactory.createToken(END);
                        }
                        input.backup(1);
                        return tokenFactory.createToken(TEXT);
                    }
                    default -> {
                        return tokenFactory.createToken(TEXT);
                    }
                }
            }
        }
    }
}
