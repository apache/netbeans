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
package org.netbeans.modules.j2ee.persistence.jpqleditor.lexer;

import java.util.Arrays;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.netbeans.api.lexer.Language;
import org.netbeans.api.lexer.TokenId;

/**
 * Tokens of the Jakarta Persistence query language (JPQL), as defined in
 * chapter 4 of the Jakarta Persistence 3.2 specification.
 *
 * @author sp153251
 */
public enum JPQLTokenId implements TokenId {

    ERROR(null, "error"),
    WHITESPACE(null, "whitespace"),
    IDENTIFIER(null, "identifier"),
    /** Positional ({@code ?1}) or named ({@code :name}) input parameter. */
    INPUT_PARAMETER(null, "field"),
    // Reserved identifiers (JPA 3.2, section 4.4.1); case-insensitive.
    ABS,
    ALL,
    AND,
    ANY,
    AS,
    ASC,
    AVG,
    BETWEEN,
    BIT_LENGTH,
    BOTH,
    BY,
    CASE,
    CEILING,
    CHAR_LENGTH,
    CHARACTER_LENGTH,
    CLASS,
    COALESCE,
    CONCAT,
    COUNT,
    CURRENT_DATE,
    CURRENT_TIME,
    CURRENT_TIMESTAMP,
    DELETE,
    DESC,
    DISTINCT,
    ELSE,
    EMPTY,
    END,
    ENTRY,
    ESCAPE,
    EXISTS,
    EXP,
    EXTRACT,
    FALSE,
    FETCH,
    FIRST,
    FLOOR,
    FROM,
    FUNCTION,
    GROUP,
    HAVING,
    IN,
    INDEX,
    INNER,
    IS,
    JOIN,
    KEY,
    LEADING,
    LAST,
    LEFT,
    LENGTH,
    LIKE,
    LOCAL,
    LN,
    LOCATE,
    LOWER,
    MAX,
    MEMBER,
    MIN,
    MOD,
    NEW,
    NOT,
    NULL,
    NULLS,
    NULLIF,
    OBJECT,
    OF,
    ON,
    OR,
    ORDER,
    OUTER,
    POSITION,
    POWER,
    REPLACE,
    RIGHT,
    ROUND,
    SELECT,
    SET,
    SIGN,
    SIZE,
    SOME,
    SQRT,
    SUBSTRING,
    SUM,
    THEN,
    TRAILING,
    TREAT,
    TRIM,
    TRUE,
    TYPE,
    UNKNOWN,
    UPDATE,
    UPPER,
    VALUE,
    WHEN,
    WHERE,

    // Keywords of the JPA 3.2 grammar that are not in the reserved list.
    CAST,
    EXCEPT,
    ID,
    INTERSECT,
    THIS,
    UNION,
    VERSION,

    // Literals (section 4.7.1)
    STRING_LITERAL(null, "string"),
    INT_LITERAL(null, "number"),
    LONG_LITERAL(null, "number"),
    FLOAT_LITERAL(null, "number"),
    DOUBLE_LITERAL(null, "number"),
    BIG_INTEGER_LITERAL(null, "number"),
    BIG_DECIMAL_LITERAL(null, "number"),

    // Separators
    LPAREN("(", "separator"),
    RPAREN(")", "separator"),
    LBRACE("{", "separator"),   // JDBC escape syntax, e.g. {d '2008-12-31'}
    RBRACE("}", "separator"),
    COMMA(",", "separator"),
    DOT(".", "separator"),

    // Operators
    EQ("=", "operator"),
    NE("<>", "operator"),
    GT(">", "operator"),
    GE(">=", "operator"),
    LT("<", "operator"),
    LE("<=", "operator"),
    PLUS("+", "operator"),
    MINUS("-", "operator"),
    STAR("*", "operator"),
    SLASH("/", "operator"),
    BARBAR("||", "operator");

    private static final Map<String, JPQLTokenId> KEYWORDS = Arrays.stream(values())
            .filter(JPQLTokenId::isKeyword)
            .collect(Collectors.toUnmodifiableMap(JPQLTokenId::name, Function.identity()));

    private static final Language<JPQLTokenId> LANGUAGE = new JPQLLanguageHierarchy().language();

    private final String fixedText;
    private final String primaryCategory;

    JPQLTokenId() {
        this(null, "keyword");
    }

    JPQLTokenId(String fixedText, String primaryCategory) {
        this.fixedText = fixedText;
        this.primaryCategory = primaryCategory;
    }

    @Override
    public String primaryCategory() {
        return primaryCategory;
    }

    /**
     * @return the text of the token when it is always the same (operators and
     * separators), {@code null} otherwise
     */
    public String fixedText() {
        return fixedText;
    }

    public boolean isKeyword() {
        return "keyword".equals(primaryCategory);
    }

    /**
     * Returns the keyword token for the given text, ignoring case as JPQL
     * keywords are case-insensitive.
     *
     * @return the keyword, or {@code null} if the text is not a keyword
     */
    public static JPQLTokenId keyword(CharSequence text) {
        return KEYWORDS.get(text.toString().toUpperCase(Locale.ROOT));
    }

    public static Language<JPQLTokenId> getLanguage() {
        return LANGUAGE;
    }
}
