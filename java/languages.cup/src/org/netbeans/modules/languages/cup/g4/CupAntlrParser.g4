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
parser grammar CupAntlrParser;

options {
    tokenVocab = CupAntlrLexer;
}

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

// CUP specification file grammar, derived from Appendix A
// ("Grammar for CUP Specification Files") of the CUP User's Manual (v0.10j).
// The original LR-friendly list productions are expressed with EBNF loops.

// CUP keywords are recognized by the lexer (see CupAntlrLexer): it emits
// keyword tokens only where the CUP grammar allows a keyword, and plain ID
// tokens for the same words elsewhere. So e.g. 'parser' is a keyword in
// "parser code {: ... :}", but part of a multipart id in
// "terminal java_cup.runtime.parser p;". The kwXxx rules name the keyword
// tokens.

kwPackage     : PACKAGE ;
kwImport      : IMPORT ;
kwCode        : CODE ;
kwAction      : ACTION ;
kwParser      : PARSER ;
kwInit        : INIT ;
kwScan        : SCAN ;
kwWith        : WITH ;
kwTerminal    : TERMINAL ;
kwNon         : NON ;
kwNonterminal : NONTERMINAL ;
kwPrecedence  : PRECEDENCE ;
kwLeft        : LEFT ;
kwRight       : RIGHT ;
kwNonassoc    : NONASSOC ;
kwStart       : START ;


// java_cup_spec ::= package_spec import_list code_parts symbol_list
//                   precedence_list start_spec production_list
javaCupSpec
    : packageSpec importSpec* codePart* symbolList precedenceList startSpec productionList EOF
    ;

// package_spec ::= PACKAGE multipart_id SEMI | empty
packageSpec
    : kwPackage multipartId SEMI
    |
    ;

// import_list ::= import_list import_spec | empty
importSpec
    : kwImport importId SEMI
    ;

// code_part ::= action_code_part | parser_code_part | init_code | scan_code
codePart
    : kwAction kwCode CODE_STRING optSemi
    | kwParser kwCode CODE_STRING optSemi
    | kwInit kwWith CODE_STRING optSemi
    | kwScan kwWith CODE_STRING optSemi
    ;

optSemi
    : SEMI
    |
    ;

// symbol_list ::= symbol_list symbol | symbol
symbolList
    : symbol+
    ;

// symbol declarations for terminals and non-terminals, with or without
// an associated (multi part) type name
symbol
    : kwTerminal typeId declaresTerm
    | kwNon kwTerminal typeId declaresNonTerm
    | kwNonterminal typeId declaresNonTerm
    | kwTerminal declaresTerm
    | kwNon kwTerminal declaresNonTerm
    | kwNonterminal declaresNonTerm
    ;

// term_name_list ::= term_name_list COMMA new_term_id | new_term_id
termNameList
    : newTermId (COMMA newTermId)*
    ;

// non_term_name_list ::= non_term_name_list COMMA new_non_term_id | new_non_term_id
nonTermNameList
    : newNonTermId (COMMA newNonTermId)*
    ;

declaresTerm
    : termNameList SEMI
    ;

declaresNonTerm
    : nonTermNameList SEMI
    ;

// precedence_list ::= precedence_l | empty
precedenceList
    : preced*
    ;

preced
    : kwPrecedence (kwLeft | kwRight | kwNonassoc) terminalList SEMI
    ;

// terminal_list ::= terminal_list COMMA terminal_id | terminal_id
terminalList
    : terminalId (COMMA terminalId)*
    ;

// start_spec ::= START WITH nt_id SEMI | empty
startSpec
    : kwStart kwWith ntId SEMI
    |
    ;

// production_list ::= production_list production | production
productionList
    : production+
    ;

production
    : ntId COLON_COLON_EQUALS rhsList SEMI
    ;

// rhs_list ::= rhs_list BAR rhs | rhs
rhsList
    : rhs (BAR rhs)*
    ;

// rhs ::= prod_part_list PERCENT_PREC term_id | prod_part_list
rhs
    : prodPartList (PERCENT_PREC termId)?
    ;

// prod_part_list ::= prod_part_list prod_part | empty
prodPartList
    : prodPart*
    ;

// prod_part ::= symbol_id opt_label | CODE_STRING
prodPart
    : symbolId optLabel
    | CODE_STRING
    ;

// opt_label ::= COLON label_id | empty
// (the lexer emits LABEL_ID for the identifier following the COLON)
optLabel
    : COLON LABEL_ID
    |
    ;

// multipart_id ::= multipart_id DOT robust_id | robust_id
multipartId
    : ID (DOT ID)* ( LT typeId ( COMMA typeId )* GT )?
    ;

// import_id ::= multipart_id DOT STAR | multipart_id
importId
    : multipartId DOT STAR
    | multipartId
    ;

typeId
    : multipartId
    | typeId LBRACK RBRACK
    ;

terminalId
    : termId
    ;

termId
    : symbolId
    ;

newTermId
    : ID
    ;

newNonTermId
    : ID
    ;

ntId
    : ID
    ;

symbolId
    : ID
    ;
