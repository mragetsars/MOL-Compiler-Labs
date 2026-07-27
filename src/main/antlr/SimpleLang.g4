grammar SimpleLang;

@header {
    package main.grammar;
}


// ===============Parser Rules===============

program: topLevelDecl* EOF;

topLevelDecl: moduleDecl | structDecl;

moduleDecl: MODULE ID (INCLUDES ID)? BEGIN memberDecl* END;
structDecl: STRUCT ID (INCLUDES ID)? BEGIN fieldDecl* END;

memberDecl: fieldDecl | methodDecl | constructorDecl;

fieldDecl: accessModifier? type ID ';';

methodDecl: accessModifier? type ID '(' paramList? ')' BEGIN statement* END;

constructorDecl: accessModifier? ID '(' paramList? ')' BEGIN statement* END;

paramList: param (',' param)*;

param: MUT? type ID;

type: INT | FLOAT | DOUBLE | CHAR | BOOL | VOID | ID;

accessModifier: PUBLIC | PRIVATE;

statement
    : varDeclStmt
    | ifStmt
    | whileStmt
    | forStmt
    | returnStmt
    | breakStmt
    | continueStmt
    | outputStmt
    | exprStmt
    ;

varDeclStmt: varDecl ';';
varDecl: MUT? type ('(' argList? ')')? ID ('=' expr)?;

ifStmt: IF '(' expr ')' BEGIN statement* END
        (ELIF '(' expr ')' BEGIN statement* END)*
        (ELSE BEGIN statement* END)? ;

whileStmt: WHILE '(' expr ')' BEGIN statement* END;

forStmt: FOR '(' forInit? ';' expr? ';' forUpdate? ')' BEGIN statement* END;

forInit: varDecl | exprList;
forUpdate: exprList;

exprList: expr (',' expr)*;

returnStmt: RETURN expr? ';';
breakStmt: BREAK ';';
continueStmt: CONTINUE ';';
outputStmt: OUTPUT expr ';';

exprStmt: expr ';';

argList: expr (',' expr)*;

expr
    : THIS                                      #thisExpr
    | ID                                        #idExpr
    | literal                                   #literalExpr
    | '(' expr ')'                              #parenExpr
    | expr '.' ID ('(' argList? ')')?           #memberAccessExpr
    | ID '(' argList? ')'                       #funcCallExpr
    | expr ('*' | '/' | '%') expr               #mulDivExpr
    | expr ('+' | '-') expr                     #addSubExpr
    | expr ('<' | '<=' | '>' | '>=') expr       #relExpr
    | expr ('==' | '!=') expr                   #eqExpr
    | expr '=' expr                             #assignExpr
    ;

literal: INT_LITERAL | FLOAT_LITERAL | BOOL_LITERAL | CHAR_LITERAL | STRING_LITERAL;


// ================Lexer Rules===============

MODULE: 'module';
STRUCT: 'struct';
INCLUDES: 'includes';
BEGIN: 'begin';
END: 'end';
PUBLIC: 'public';
PRIVATE: 'private';
MUT: 'mut';
RETURN: 'return';
IF: 'if';
ELIF: 'elif';
ELSE: 'else';
WHILE: 'while';
FOR: 'for';
BREAK: 'break';
CONTINUE: 'continue';
INT: 'int';
FLOAT: 'float';
DOUBLE: 'double';
CHAR: 'char';
BOOL: 'bool';
VOID: 'void';
THIS: 'this';
OUTPUT: 'output';

BOOL_LITERAL: 'true' | 'false';
INT_LITERAL: [0-9]+;
FLOAT_LITERAL: [0-9]+ '.' [0-9]+;
CHAR_LITERAL: '\'' . '\'';
STRING_LITERAL: '"' ~["\r\n]* '"';

ID: [a-zA-Z_] [a-zA-Z0-9_]*;

WS: [ \t\r\n]+ -> skip;
LINE_COMMENT: '//' ~[\r\n]* -> skip;
BLOCK_COMMENT: '/*' .*? '*/' -> skip;