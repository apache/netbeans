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

import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import org.netbeans.api.lexer.PartType;
import org.netbeans.api.lexer.Token;
import org.netbeans.api.lexer.TokenHierarchy;
import org.netbeans.api.lexer.TokenSequence;

import static org.junit.Assert.assertEquals;
import static org.netbeans.modules.j2ee.persistence.jpqleditor.lexer.JPQLTokenId.*;

public class JPQLLexerTest {

    @Test
    public void testKeywordsAreCaseInsensitive() {
        assertTokens("SELECT select SeLeCt",
                SELECT, "SELECT", WHITESPACE, " ", SELECT, "select", WHITESPACE, " ", SELECT, "SeLeCt");
    }

    @Test
    public void testSimpleQuery() {
        assertTokens("select e from Employee e where e.salary >= 1000 order by e.name desc nulls last",
                SELECT, "select", WHITESPACE, " ", IDENTIFIER, "e", WHITESPACE, " ",
                FROM, "from", WHITESPACE, " ", IDENTIFIER, "Employee", WHITESPACE, " ", IDENTIFIER, "e", WHITESPACE, " ",
                WHERE, "where", WHITESPACE, " ", IDENTIFIER, "e", DOT, ".", IDENTIFIER, "salary", WHITESPACE, " ",
                GE, ">=", WHITESPACE, " ", INT_LITERAL, "1000", WHITESPACE, " ",
                ORDER, "order", WHITESPACE, " ", BY, "by", WHITESPACE, " ",
                IDENTIFIER, "e", DOT, ".", IDENTIFIER, "name", WHITESPACE, " ", DESC, "desc", WHITESPACE, " ",
                NULLS, "nulls", WHITESPACE, " ", LAST, "last");
    }

    @Test
    public void testIdentifierStartingWithKeyword() {
        assertTokens("selection orders _x $y",
                IDENTIFIER, "selection", WHITESPACE, " ", IDENTIFIER, "orders", WHITESPACE, " ",
                IDENTIFIER, "_x", WHITESPACE, " ", IDENTIFIER, "$y");
    }

    @Test
    public void testStrings() {
        assertTokens("'abc' 'it''s' ''",
                STRING_LITERAL, "'abc'", WHITESPACE, " ", STRING_LITERAL, "'it''s'", WHITESPACE, " ",
                STRING_LITERAL, "''");
    }

    @Test
    public void testUnterminatedString() {
        TokenSequence<JPQLTokenId> ts = sequence("x = 'abc");
        Token<JPQLTokenId> last = null;
        while (ts.moveNext()) {
            last = ts.token();
        }
        assertEquals(STRING_LITERAL, last.id());
        assertEquals("'abc", last.text().toString());
        assertEquals(PartType.START, last.partType());
    }

    @Test
    public void testNumbers() {
        assertTokens("1 10L 1.5 .5 1e10 1.5E-3 2f 3.0d 10BI 1.5bd 7bd",
                INT_LITERAL, "1", WHITESPACE, " ", LONG_LITERAL, "10L", WHITESPACE, " ",
                DOUBLE_LITERAL, "1.5", WHITESPACE, " ", DOUBLE_LITERAL, ".5", WHITESPACE, " ",
                DOUBLE_LITERAL, "1e10", WHITESPACE, " ", DOUBLE_LITERAL, "1.5E-3", WHITESPACE, " ",
                FLOAT_LITERAL, "2f", WHITESPACE, " ", DOUBLE_LITERAL, "3.0d", WHITESPACE, " ",
                BIG_INTEGER_LITERAL, "10BI", WHITESPACE, " ", BIG_DECIMAL_LITERAL, "1.5bd", WHITESPACE, " ",
                BIG_DECIMAL_LITERAL, "7bd");
    }

    @Test
    public void testNumberFollowedByIdentifier() {
        assertTokens("1between", INT_LITERAL, "1", BETWEEN, "between");
    }

    @Test
    public void testParameters() {
        assertTokens("?1 :name ?",
                INPUT_PARAMETER, "?1", WHITESPACE, " ", INPUT_PARAMETER, ":name", WHITESPACE, " ", ERROR, "?");
    }

    @Test
    public void testMalformedPositionalParameter() {
        assertTokens("u.id = ?4599559595995aad949494?",
                IDENTIFIER, "u", DOT, ".", ID, "id", WHITESPACE, " ", EQ, "=", WHITESPACE, " ",
                ERROR, "?4599559595995aad949494", ERROR, "?");
        assertTokens("?1 =?2", INPUT_PARAMETER, "?1", WHITESPACE, " ", EQ, "=", INPUT_PARAMETER, "?2");
    }

    @Test
    public void testPositionalParameterRange() {
        assertTokens("?2147483647 ?2147483648 ?499999999999999999999999999999 ?0 ?000 ?007",
                INPUT_PARAMETER, "?2147483647", WHITESPACE, " ", ERROR, "?2147483648", WHITESPACE, " ",
                ERROR, "?499999999999999999999999999999", WHITESPACE, " ", ERROR, "?0", WHITESPACE, " ",
                ERROR, "?000", WHITESPACE, " ", INPUT_PARAMETER, "?007");
        // at the end of input
        assertTokens("x=?99999999999", IDENTIFIER, "x", EQ, "=", ERROR, "?99999999999");
    }

    @Test
    public void testOperators() {
        assertTokens("= <> < <= > >= + - * / || ( ) , { }",
                EQ, "=", WHITESPACE, " ", NE, "<>", WHITESPACE, " ", LT, "<", WHITESPACE, " ", LE, "<=", WHITESPACE, " ",
                GT, ">", WHITESPACE, " ", GE, ">=", WHITESPACE, " ", PLUS, "+", WHITESPACE, " ",
                MINUS, "-", WHITESPACE, " ", STAR, "*", WHITESPACE, " ", SLASH, "/", WHITESPACE, " ",
                BARBAR, "||", WHITESPACE, " ", LPAREN, "(", WHITESPACE, " ", RPAREN, ")", WHITESPACE, " ",
                COMMA, ",", WHITESPACE, " ", LBRACE, "{", WHITESPACE, " ", RBRACE, "}");
    }

    @Test
    public void testInvalidCharacters() {
        assertTokens("a != b;", IDENTIFIER, "a", WHITESPACE, " ", ERROR, "!", EQ, "=", WHITESPACE, " ",
                IDENTIFIER, "b", ERROR, ";");
    }

    @Test
    public void testSetOperations() {
        assertTokens("union intersect except",
                UNION, "union", WHITESPACE, " ", INTERSECT, "intersect", WHITESPACE, " ", EXCEPT, "except");
    }

    private static TokenSequence<JPQLTokenId> sequence(String text) {
        TokenHierarchy<String> th = TokenHierarchy.create(text, JPQLTokenId.getLanguage());
        return th.tokenSequence(JPQLTokenId.getLanguage());
    }

    private static void assertTokens(String text, Object... expected) {
        TokenSequence<JPQLTokenId> ts = sequence(text);
        List<Object> actual = new ArrayList<>();
        while (ts.moveNext()) {
            actual.add(ts.token().id());
            actual.add(ts.token().text().toString());
        }
        assertEquals(List.of(expected), actual);
    }
}
