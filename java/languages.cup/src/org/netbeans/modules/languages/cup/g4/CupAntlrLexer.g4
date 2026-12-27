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
lexer grammar CupAntlrLexer;

@header{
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
 package org.netbeans.modules.languages.cup.g4;
}

tokens {
    ERROR
}

channels { OFF_CHANNEL, COMMENT_CHANNEL }

// The CUP keywords are recognized by the lexer. Words like 'parser' or
// 'terminal' are keywords only where the CUP grammar allows a keyword, but
// can be used as identifiers elsewhere (e.g. as part of a multipart id in
// "terminal java_cup.runtime.parser p;"). This is handled with lexer modes:
//
// DEFAULT_MODE  Start of a statement: the keywords are recognized here. The
//               mode is also kept after a keyword that is followed by a
//               second keyword ('action', 'parser', 'init', 'scan', 'non',
//               'precedence', 'start').
// DECLARATION   Rest of a package, import, terminal, nonterminal, precedence
//               or start declaration, up to the terminating SEMI: every word
//               is an identifier. Also left by a CODE_STRING, which ends a
//               code part.
// PRODUCTION    Body of a production, up to the terminating SEMI: every word
//               is an identifier. A COLON switches to LABEL.
// LABEL         Directly after a COLON in a production body: the next word
//               is a LABEL_ID. Any other token switches back to PRODUCTION.
//
// Lexer rules are not shared between modes, so each mode defines the
// complete set of non-keyword tokens. COLON_COLON_EQUALS and SEMI are
// present in every mode and switch to the mode of the following context,
// so that the lexer recovers from a syntax error at the latest at the next
// statement.

// Bodies of the tokens that are defined in every mode

fragment ID_BODY            : [\p{Letter}\p{Sc}\p{Pc}\p{Nd}\p{Nl}\p{Mn}\p{Mc}]+ ;
fragment CODE_STRING_BODY   : '{:' .*? (':}' | EOF) ;
fragment BLOCK_COMMENT_BODY : '/*' .*? ('*/' | EOF) ;
fragment LINE_COMMENT_BODY  : '//' ~ [\r\n]* ;
fragment WS_BODY            : [ \t\r\n\f]+ ;

// DEFAULT_MODE: start of a statement

// keywords that are followed by identifiers
PACKAGE     : 'package'     -> mode (DECLARATION) ;
IMPORT      : 'import'     -> mode (DECLARATION) ;
TERMINAL    : 'terminal'    -> mode (DECLARATION) ;
NONTERMINAL : 'nonterminal' -> mode (DECLARATION) ;

// keywords that are followed by a second keyword: stay in DEFAULT_MODE
ACTION      : 'action' ;
PARSER      : 'parser' ;
INIT        : 'init' ;
SCAN        : 'scan' ;
NON         : 'non' ;
PRECEDENCE  : 'precedence' ;
START       : 'start' ;

// second keywords, followed by identifiers or a code string
CODE        : 'code'     -> mode (DECLARATION) ;
WITH        : 'with'     -> mode (DECLARATION) ;
LEFT        : 'left'     -> mode (DECLARATION) ;
RIGHT       : 'right'    -> mode (DECLARATION) ;
NONASSOC    : 'nonassoc' -> mode (DECLARATION) ;

// operators and punctuation

COLON_COLON_EQUALS : '::=' -> mode (PRODUCTION) ;
PERCENT_PREC       : '%prec' ;
SEMI               : ';' ;
COMMA              : ',' ;
DOT                : '.' ;
STAR               : '*' ;
BAR                : '|' ;
COLON              : ':' ;
LBRACK             : '[' ;
RBRACK             : ']' ;
LT                 : '<' ;
GT                 : '>' ;

// code string: java code enclosed in {: and :}
// (contents are recorded verbatim, nesting is not tracked here)

CODE_STRING
   : CODE_STRING_BODY
   ;

ID
   : ID_BODY
   ;

// skipped

BLOCK_COMMENT
   : BLOCK_COMMENT_BODY -> channel (COMMENT_CHANNEL)
   ;

LINE_COMMENT
   : LINE_COMMENT_BODY -> channel (COMMENT_CHANNEL)
   ;

WS
   : WS_BODY -> channel (OFF_CHANNEL)
   ;

// DECLARATION: rest of a declaration; identifiers may be spelled like keywords

mode DECLARATION ;

ID_DECLARATION : ID_BODY -> type (ID) ;

COLON_COLON_EQUALS_DECLARATION : '::='  -> type (COLON_COLON_EQUALS), mode (PRODUCTION) ;
PERCENT_PREC_DECLARATION       : '%prec' -> type (PERCENT_PREC) ;
SEMI_DECLARATION               : ';'  -> type (SEMI), mode (DEFAULT_MODE) ;
COMMA_DECLARATION              : ','  -> type (COMMA) ;
DOT_DECLARATION                : '.'  -> type (DOT) ;
STAR_DECLARATION               : '*'  -> type (STAR) ;
BAR_DECLARATION                : '|'  -> type (BAR) ;
COLON_DECLARATION              : ':'  -> type (COLON) ;
LBRACK_DECLARATION             : '['  -> type (LBRACK) ;
RBRACK_DECLARATION             : ']'  -> type (RBRACK) ;
LT_DECLARATION                 : '<'  -> type (LT) ;
GT_DECLARATION                 : '>'  -> type (GT) ;

// a code string terminates a code part, the next statement follows
CODE_STRING_DECLARATION : CODE_STRING_BODY -> type (CODE_STRING), mode (DEFAULT_MODE) ;

BLOCK_COMMENT_DECLARATION : BLOCK_COMMENT_BODY -> type (BLOCK_COMMENT), channel (COMMENT_CHANNEL) ;
LINE_COMMENT_DECLARATION  : LINE_COMMENT_BODY  -> type (LINE_COMMENT), channel (COMMENT_CHANNEL) ;
WS_DECLARATION            : WS_BODY            -> type (WS), channel (OFF_CHANNEL) ;

// PRODUCTION: body of a production; identifiers may be spelled like keywords

mode PRODUCTION ;

ID_PRODUCTION : ID_BODY -> type (ID) ;

COLON_COLON_EQUALS_PRODUCTION : '::='   -> type (COLON_COLON_EQUALS) ;
PERCENT_PREC_PRODUCTION       : '%prec' -> type (PERCENT_PREC) ;
SEMI_PRODUCTION               : ';'  -> type (SEMI), mode (DEFAULT_MODE) ;
COMMA_PRODUCTION              : ','  -> type (COMMA) ;
DOT_PRODUCTION                : '.'  -> type (DOT) ;
STAR_PRODUCTION               : '*'  -> type (STAR) ;
BAR_PRODUCTION                : '|'  -> type (BAR) ;
COLON_PRODUCTION              : ':'  -> type (COLON), mode (LABEL) ;
LBRACK_PRODUCTION             : '['  -> type (LBRACK) ;
RBRACK_PRODUCTION             : ']'  -> type (RBRACK) ;
LT_PRODUCTION                 : '<'  -> type (LT) ;
GT_PRODUCTION                 : '>'  -> type (GT) ;

CODE_STRING_PRODUCTION : CODE_STRING_BODY -> type (CODE_STRING) ;

BLOCK_COMMENT_PRODUCTION : BLOCK_COMMENT_BODY -> type (BLOCK_COMMENT), channel (COMMENT_CHANNEL) ;
LINE_COMMENT_PRODUCTION  : LINE_COMMENT_BODY  -> type (LINE_COMMENT), channel (COMMENT_CHANNEL) ;
WS_PRODUCTION            : WS_BODY            -> type (WS), channel (OFF_CHANNEL) ;

// LABEL: after a COLON in a production body; the identifier is the label

mode LABEL ;

LABEL_ID : ID_BODY -> mode (PRODUCTION) ;

BLOCK_COMMENT_LABEL : BLOCK_COMMENT_BODY -> type (BLOCK_COMMENT), channel (COMMENT_CHANNEL) ;
LINE_COMMENT_LABEL  : LINE_COMMENT_BODY  -> type (LINE_COMMENT), channel (COMMENT_CHANNEL) ;
WS_LABEL            : WS_BODY            -> type (WS), channel (OFF_CHANNEL) ;
