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

import org.netbeans.api.lexer.PartType;
import org.netbeans.api.lexer.Token;
import org.netbeans.spi.lexer.Lexer;
import org.netbeans.spi.lexer.LexerInput;
import org.netbeans.spi.lexer.LexerRestartInfo;
import org.netbeans.spi.lexer.TokenFactory;

/**
 * Lexer for JPQL, following the lexical rules of chapter 4 of the Jakarta
 * Persistence 3.2 specification:
 * <ul>
 * <li>identifiers use the Java identifier rules, keywords are case-insensitive;</li>
 * <li>string literals are enclosed in single quotes, a quote is escaped by
 *     doubling it ({@code 'literal''s'}), Java escapes are not supported;</li>
 * <li>numeric literals use Java or SQL syntax with optional suffixes
 *     {@code L}, {@code F}, {@code D}, {@code BI} and {@code BD} (case-insensitive);</li>
 * <li>input parameters are positional ({@code ?1}) or named ({@code :name});</li>
 * <li>operators are {@code = <> > >= < <= + - * / ||};</li>
 * <li>there are no comments.</li>
 * </ul>
 * Tokens never span lexer states, so {@link #state()} is always {@code null}.
 *
 * @author sp153251
 */
public class JPQLLexer implements Lexer<JPQLTokenId> {

    private static final int EOF = LexerInput.EOF;

    private final LexerInput input;
    private final TokenFactory<JPQLTokenId> factory;
    private State state = State.INIT;

    JPQLLexer(LexerRestartInfo<JPQLTokenId> info) {
        this.input = info.input();
        this.factory = info.tokenFactory();
    }

    @Override
    public Token<JPQLTokenId> nextToken() {
        state = State.INIT;
        for (;;) {
            int actChar = input.read();
            switch (state) {
                // The initial state (start of a new token).
                case INIT:
                    switch (actChar) {
                        case EOF:
                            return null;
                        case '\'':
                            state = State.ISI_STRING;
                            break;
                        case '?':
                            state = State.ISA_QUESTION;
                            break;
                        case ':':
                            state = State.ISA_COLON;
                            break;
                        case '<':
                            state = State.ISA_LT;
                            break;
                        case '>':
                            state = State.ISA_GT;
                            break;
                        case '|':
                            state = State.ISA_BAR;
                            break;
                        case '.':
                            state = State.ISA_DOT;
                            break;
                        case '=':
                            return token(JPQLTokenId.EQ);
                        case '+':
                            return token(JPQLTokenId.PLUS);
                        case '-':
                            return token(JPQLTokenId.MINUS);
                        case '*':
                            return token(JPQLTokenId.STAR);
                        case '/':
                            return token(JPQLTokenId.SLASH);
                        case '(':
                            return token(JPQLTokenId.LPAREN);
                        case ')':
                            return token(JPQLTokenId.RPAREN);
                        case '{':
                            return token(JPQLTokenId.LBRACE);
                        case '}':
                            return token(JPQLTokenId.RBRACE);
                        case ',':
                            return token(JPQLTokenId.COMMA);
                        default:
                            if (Character.isWhitespace(actChar)) {
                                state = State.ISI_WHITESPACE;
                            } else if (isDigit(actChar)) {
                                state = State.ISI_INT;
                            } else if (isIdentifierStart(actChar)) {
                                state = State.ISI_IDENTIFIER;
                            } else {
                                // Not a JPQL character, e.g. '!', ';', '"', '%'.
                                return token(JPQLTokenId.ERROR);
                            }
                            break;
                    }
                    break;

                // Inside a whitespace token.
                case ISI_WHITESPACE:
                    if (!Character.isWhitespace(actChar)) {
                        return backupAndToken(1, JPQLTokenId.WHITESPACE);
                    }
                    break;

                // Inside an identifier or a keyword.
                case ISI_IDENTIFIER:
                    if (!isIdentifierPart(actChar)) {
                        input.backup(1);
                        return keywordOrIdentifier();
                    }
                    break;

                // Inside a string literal.
                case ISI_STRING:
                    switch (actChar) {
                        case '\'':
                            state = State.ISA_QUOTE_IN_STRING;
                            break;
                        case EOF:
                            // Unterminated string.
                            return factory.createToken(JPQLTokenId.STRING_LITERAL,
                                    input.readLength(), PartType.START);
                    }
                    break;

                // After a quote inside a string literal: either the end of
                // the string or an escaped quote ('').
                case ISA_QUOTE_IN_STRING:
                    if (actChar == '\'') {
                        state = State.ISI_STRING;
                    } else {
                        return backupAndToken(1, JPQLTokenId.STRING_LITERAL);
                    }
                    break;

                // After '?': a positional parameter needs a number.
                case ISA_QUESTION:
                    if (isDigit(actChar)) {
                        state = State.ISI_POSITIONAL_PARAMETER;
                    } else {
                        return backupAndToken(1, JPQLTokenId.ERROR);
                    }
                    break;

                case ISI_POSITIONAL_PARAMETER:
                    if (isIdentifierPart(actChar) && !isDigit(actChar)) {
                        // ?12abc: a positional parameter is digits only
                        state = State.ISI_INVALID_PARAMETER;
                    } else if (!isDigit(actChar)) {
                        input.backup(1);
                        return positionalParameter();
                    }
                    break;

                // Rest of a malformed positional parameter, marked as one error.
                case ISI_INVALID_PARAMETER:
                    if (!isIdentifierPart(actChar)) {
                        return backupAndToken(1, JPQLTokenId.ERROR);
                    }
                    break;

                // After ':': a named parameter needs an identifier.
                case ISA_COLON:
                    if (isIdentifierStart(actChar)) {
                        state = State.ISI_NAMED_PARAMETER;
                    } else {
                        return backupAndToken(1, JPQLTokenId.ERROR);
                    }
                    break;

                case ISI_NAMED_PARAMETER:
                    if (!isIdentifierPart(actChar)) {
                        return backupAndToken(1, JPQLTokenId.INPUT_PARAMETER);
                    }
                    break;

                case ISA_LT:
                    switch (actChar) {
                        case '=':
                            return token(JPQLTokenId.LE);
                        case '>':
                            return token(JPQLTokenId.NE);
                        default:
                            return backupAndToken(1, JPQLTokenId.LT);
                    }

                case ISA_GT:
                    if (actChar == '=') {
                        return token(JPQLTokenId.GE);
                    }
                    return backupAndToken(1, JPQLTokenId.GT);

                // A single '|' is not a JPQL operator, only '||'.
                case ISA_BAR:
                    if (actChar == '|') {
                        return token(JPQLTokenId.BARBAR);
                    }
                    return backupAndToken(1, JPQLTokenId.ERROR);

                // After '.': a path separator or the start of a number (.5).
                case ISA_DOT:
                    if (isDigit(actChar)) {
                        state = State.ISI_DOUBLE;
                    } else {
                        return backupAndToken(1, JPQLTokenId.DOT);
                    }
                    break;

                // Inside the integer part of a number.
                case ISI_INT:
                    switch (actChar) {
                        case '.':
                            state = State.ISI_DOUBLE;
                            break;
                        case 'e': case 'E':
                            state = State.ISA_EXP;
                            break;
                        case 'l': case 'L':
                            return token(JPQLTokenId.LONG_LITERAL);
                        case 'f': case 'F':
                            return token(JPQLTokenId.FLOAT_LITERAL);
                        case 'd': case 'D':
                            return token(JPQLTokenId.DOUBLE_LITERAL);
                        case 'b': case 'B':
                            state = State.ISA_B_AFTER_INT;
                            break;
                        default:
                            if (!isDigit(actChar)) {
                                return backupAndToken(1, JPQLTokenId.INT_LITERAL);
                            }
                    }
                    break;

                // Inside the fraction part of a number.
                case ISI_DOUBLE:
                    switch (actChar) {
                        case 'e': case 'E':
                            state = State.ISA_EXP;
                            break;
                        case 'f': case 'F':
                            return token(JPQLTokenId.FLOAT_LITERAL);
                        case 'd': case 'D':
                            return token(JPQLTokenId.DOUBLE_LITERAL);
                        case 'b': case 'B':
                            state = State.ISA_B_AFTER_DOUBLE;
                            break;
                        case 'l': case 'L':
                        case '.':
                            // 1.5L or 1.2.3
                            return token(JPQLTokenId.ERROR);
                        default:
                            if (!isDigit(actChar)) {
                                return backupAndToken(1, JPQLTokenId.DOUBLE_LITERAL);
                            }
                    }
                    break;

                // After the 'e' of an exponent.
                case ISA_EXP:
                    if (actChar == '+' || actChar == '-') {
                        state = State.ISA_EXP_SIGN;
                    } else if (isDigit(actChar)) {
                        state = State.ISI_EXP;
                    } else {
                        return backupAndToken(1, JPQLTokenId.ERROR);
                    }
                    break;

                // After the sign of an exponent.
                case ISA_EXP_SIGN:
                    if (isDigit(actChar)) {
                        state = State.ISI_EXP;
                    } else {
                        return backupAndToken(1, JPQLTokenId.ERROR);
                    }
                    break;

                // Inside the digits of an exponent.
                case ISI_EXP:
                    switch (actChar) {
                        case 'f': case 'F':
                            return token(JPQLTokenId.FLOAT_LITERAL);
                        case 'd': case 'D':
                            return token(JPQLTokenId.DOUBLE_LITERAL);
                        case 'b': case 'B':
                            state = State.ISA_B_AFTER_DOUBLE;
                            break;
                        default:
                            if (!isDigit(actChar)) {
                                return backupAndToken(1, JPQLTokenId.DOUBLE_LITERAL);
                            }
                    }
                    break;

                // After 'b' following an integer: BI or BD suffix.
                case ISA_B_AFTER_INT:
                    switch (actChar) {
                        case 'i': case 'I':
                            return token(JPQLTokenId.BIG_INTEGER_LITERAL);
                        case 'd': case 'D':
                            return token(JPQLTokenId.BIG_DECIMAL_LITERAL);
                        default:
                            // Not a suffix, the 'b' starts the next token.
                            return backupAndToken(2, JPQLTokenId.INT_LITERAL);
                    }

                // After 'b' following a decimal number: only BD is allowed.
                case ISA_B_AFTER_DOUBLE:
                    switch (actChar) {
                        case 'd': case 'D':
                            return token(JPQLTokenId.BIG_DECIMAL_LITERAL);
                        case 'i': case 'I':
                            // BigInteger needs an exact integer literal.
                            return token(JPQLTokenId.ERROR);
                        default:
                            return backupAndToken(2, JPQLTokenId.DOUBLE_LITERAL);
                    }

                default:
                    throw new IllegalStateException("Unhandled state " + state); // NOI18N
            }
        }
    }

    @Override
    public Object state() {
        return null;
    }

    @Override
    public void release() {
    }

    private Token<JPQLTokenId> token(JPQLTokenId id) {
        state = State.INIT;
        return factory.createToken(id);
    }

    /**
     * Returns the characters read so far, minus the last {@code count} ones
     * (a possibly read EOF counts as one), as a token of the given id.
     */
    private Token<JPQLTokenId> backupAndToken(int count, JPQLTokenId id) {
        input.backup(count);
        return token(id);
    }

    /**
     * Positional parameters are numbered from 1 and the number is a Java
     * {@code int} (it is passed to {@code Query.setParameter(int, Object)}),
     * so {@code ?0} and numbers above {@link Integer#MAX_VALUE} are errors.
     */
    private Token<JPQLTokenId> positionalParameter() {
        CharSequence text = input.readText(); // "?" followed by digits
        int start = 1;
        while (start < text.length() - 1 && text.charAt(start) == '0') {
            start++; // skip leading zeros, ?007 is parameter 7
        }
        CharSequence digits = text.subSequence(start, text.length());
        String max = String.valueOf(Integer.MAX_VALUE);
        boolean valid = !"0".contentEquals(digits)
                && (digits.length() < max.length()
                    || (digits.length() == max.length() && digits.toString().compareTo(max) <= 0));
        return token(valid ? JPQLTokenId.INPUT_PARAMETER : JPQLTokenId.ERROR);
    }

    private Token<JPQLTokenId> keywordOrIdentifier() {
        JPQLTokenId keyword = JPQLTokenId.keyword(input.readText());
        return token(keyword != null ? keyword : JPQLTokenId.IDENTIFIER);
    }

    private static boolean isDigit(int c) {
        return c >= '0' && c <= '9';
    }

    // Surrogate pairs are read as two chars, accept both halves so that
    // identifiers with supplementary characters are not split.
    private static boolean isIdentifierStart(int c) {
        return c != EOF && (Character.isJavaIdentifierStart(c) || Character.isSurrogate((char) c));
    }

    private static boolean isIdentifierPart(int c) {
        return c != EOF && (Character.isJavaIdentifierPart(c) || Character.isSurrogate((char) c));
    }

    private enum State {
        INIT,
        ISI_WHITESPACE,             // inside whitespace
        ISI_IDENTIFIER,             // inside an identifier or keyword
        ISI_STRING,                 // inside a string literal
        ISA_QUOTE_IN_STRING,        // after a quote inside a string literal
        ISA_QUESTION,               // after '?'
        ISI_POSITIONAL_PARAMETER,   // inside ?123
        ISI_INVALID_PARAMETER,      // inside ?123abc
        ISA_COLON,                  // after ':'
        ISI_NAMED_PARAMETER,        // inside :name
        ISA_LT,                     // after '<'
        ISA_GT,                     // after '>'
        ISA_BAR,                    // after '|'
        ISA_DOT,                    // after '.'
        ISI_INT,                    // inside the integer part of a number
        ISI_DOUBLE,                 // inside the fraction part of a number
        ISA_EXP,                    // after 'e' of an exponent
        ISA_EXP_SIGN,               // after the sign of an exponent
        ISI_EXP,                    // inside the exponent digits
        ISA_B_AFTER_INT,            // after 'b' following an integer
        ISA_B_AFTER_DOUBLE          // after 'b' following a decimal number
    }
}
