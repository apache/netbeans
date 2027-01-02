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
package org.netbeans.modules.languages.cup.lexer;

import java.util.Collection;
import java.util.EnumSet;
import org.netbeans.api.lexer.InputAttributes;
import org.netbeans.api.lexer.LanguagePath;
import org.netbeans.api.lexer.Token;
import org.netbeans.api.lexer.TokenId;
import org.netbeans.spi.lexer.LanguageEmbedding;
import org.netbeans.spi.lexer.LanguageHierarchy;
import org.netbeans.api.lexer.Language;

public enum CupTokenId implements TokenId {
    PACKAGE("keyword"), // NOI18N
    IMPORT("keyword"), // NOI18N
    CODE("keyword"), // NOI18N
    ACTION("keyword"), // NOI18N
    PARSER("keyword"), // NOI18N
    INIT("keyword"), // NOI18N
    SCAN("keyword"), // NOI18N
    WITH("keyword"), // NOI18N
    TERMINAL("keyword"), // NOI18N
    NON("keyword"), // NOI18N
    NONTERMINAL("keyword"), // NOI18N
    PRECEDENCE("keyword"), // NOI18N
    LEFT("keyword"), // NOI18N
    RIGHT("keyword"), // NOI18N
    NONASSOC("keyword"), // NOI18N
    START("keyword"), // NOI18N
    ID("identifier"), // NOI18N
    LABEL_ID("label"), // NOI18N
    BLOCK_COMMENT("comment"), // NOI18N
    LINE_COMMENT("comment"), // NOI18N
    WS("whitespace"), // NOI18N
    CODE_STRING("mod-custom1"), // NOI18N
    COLON_COLON_EQUALS("operator"), // NOI18N
    PERCENT_PREC("operator"), // NOI18N
    SEMI("operator"), // NOI18N
    COMMA("operator"), // NOI18N
    DOT("operator"), // NOI18N
    STAR("operator"), // NOI18N
    BAR("operator"), // NOI18N
    COLON("operator"), // NOI18N
    RBRACK("identifier"), // NOI18N
    LBRACK("identifier"), // NOI18N
    LT("identifier"), // NOI18N
    GT("identifier"), // NOI18N
    ERROR("error");
    private final String primaryCategory;

    CupTokenId(String category) {
        this.primaryCategory = category;
    }

    @Override
    public String primaryCategory() {
        return primaryCategory;
    }

    public static abstract class CupLanguageHierarchy extends LanguageHierarchy<CupTokenId> {

        @Override
        protected Collection<CupTokenId> createTokenIds() {
            return EnumSet.allOf(CupTokenId.class);
        }

        @Override
        protected LanguageEmbedding<? extends TokenId> embedding(Token<CupTokenId> token,
                LanguagePath languagePath, InputAttributes inputAttributes) {

            Language<?> javaLanguage = Language.find("text/x-java");
            if (javaLanguage == null) {
                return null;
            }
            return switch (token.id()) {
                case CODE_STRING ->
                    LanguageEmbedding.create(javaLanguage, 2, 2, false);
                default ->
                    null;
            };
        }
    }
}
