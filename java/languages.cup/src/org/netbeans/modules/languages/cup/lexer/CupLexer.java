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

import org.netbeans.api.lexer.Token;
import org.netbeans.modules.languages.cup.g4.CupAntlrLexer;

import static org.netbeans.modules.languages.cup.g4.CupAntlrLexer.*;

import org.netbeans.spi.lexer.*;
import org.netbeans.spi.lexer.antlr4.AbstractAntlrLexerBridge;

public class CupLexer extends AbstractAntlrLexerBridge<CupAntlrLexer, CupTokenId> {

    public CupLexer(LexerRestartInfo<CupTokenId> info) {
        super(info, CupAntlrLexer::new);
        //Unrecognized characters produce an ERROR token through the bridge's
        //EOF fallback, don't report them on the console as well.
        lexer.removeErrorListener(org.antlr.v4.runtime.ConsoleErrorListener.INSTANCE);
    }

    @Override
    public Object state() {
        return new State(lexer);
    }

    @Override
    protected Token<CupTokenId> mapToken(org.antlr.v4.runtime.Token antlrToken) {
        String symbolicName = CupAntlrLexer.VOCABULARY.getSymbolicName(antlrToken.getType());
        try {
            return token(CupTokenId.valueOf(symbolicName));
        } catch (IllegalArgumentException ex) {
            return groupToken(CupTokenId.ERROR, ERROR);
        }
    }

    private static class State extends AbstractAntlrLexerBridge.LexerState<CupAntlrLexer> {

        public State(CupAntlrLexer lexer) {
            super(lexer);
        }

        @Override
        public void restore(CupAntlrLexer lexer) {
            super.restore(lexer);
        }
    }

}
