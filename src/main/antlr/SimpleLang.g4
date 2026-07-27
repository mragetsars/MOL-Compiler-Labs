grammar SimpleLang;

@header {
    package main.grammar;
    import main.ast.core.*;
    import main.ast.declarations.*;
    import main.ast.declarations.Module;
    import main.ast.types.*;
    import main.ast.expressions.*;
    import main.ast.expressions.literals.*;
    import main.ast.statements.*;
    import java.util.*;
}

@parser::members {
    private Location makePlainLocation(List<Token> names) {
        if (names == null || names.isEmpty()) {
            return null;
        }
        if (names.size() == 1) {
            SimpleLoc simple = new SimpleLoc(new Identifier(names.get(0).getText()));
            simple.setLine(names.get(0).getLine());
            return simple;
        }
        Location tail = makePlainLocation(names.subList(1, names.size()));
        MemberLoc member = new MemberLoc(new Identifier(names.get(0).getText()), tail);
        member.setLine(names.get(0).getLine());
        return member;
    }

    private Location makeLocation(List<Token> names, boolean startsWithThis, int thisLine) {
        if (startsWithThis) {
            ThisLoc thisLoc = new ThisLoc();
            thisLoc.setLine(thisLine);
            if (names != null && !names.isEmpty()) {
                thisLoc.setLoc(makePlainLocation(names));
            }
            return thisLoc;
        }
        return makePlainLocation(names);
    }

    private char parseCharLiteral(String text) {
        if (text == null || text.length() < 3) {
            return '\0';
        }
        if (text.length() >= 4 && text.charAt(1) == '\\') {
            switch (text.charAt(2)) {
                case 'n': return '\n';
                case 't': return '\t';
                case 'r': return '\r';
                case '\\': return '\\';
                case '\'': return '\'';
                default: return text.charAt(2);
            }
        }
        return text.charAt(1);
    }
}

program returns [Program programRet]
    :
        { $programRet = new Program(); $programRet.setLine(0); }
        (t=topLevelDecl { $programRet.addTopLevelDeclaration($t.topLevelDeclRet); })*
        EOF
    ;

topLevelDecl returns [TopLevelDecl topLevelDeclRet]
    :
        m=module { $topLevelDeclRet = $m.moduleRet; }
    |
        s=structDef { $topLevelDeclRet = $s.structRet; }
    ;

module returns [Module moduleRet]
    :
        k=KW_MODULE i=ID
        {
            $moduleRet = new Module(new Identifier($i.text));
            $moduleRet.setLine($k.line);
        }
        (KW_INCLUDES i1=ID { $moduleRet.addInclude(new Identifier($i1.text)); }
            (COMMA i2=ID { $moduleRet.addInclude(new Identifier($i2.text)); })*)?
        KW_BEGIN
        (m=member { $moduleRet.addMember($m.memberRet); })*
        KW_END
    ;

structDef returns [Struct structRet]
    :
        k=KW_STRUCT i=ID
        {
            $structRet = new Struct(new Identifier($i.text));
            $structRet.setLine($k.line);
        }
        KW_BEGIN
        (m=member { $structRet.addMember($m.memberRet); })*
        KW_END
    ;

member returns [Member memberRet]
@init { AccessModifier am = null; }
    :
        (a=accessModifier { am = $a.accessModifierRet; })?
        (
            m=method_decl
            {
                MethodDecl methodDecl = new MethodDecl();
                methodDecl.setMethod($m.methodRet);
                methodDecl.setAccessModifier(am);
                methodDecl.setLine($m.methodRet.getLine());
                $memberRet = methodDecl;
            }
        |
            v=vardecl SEMI
            {
                VarDecl varDecl = new VarDecl();
                varDecl.setVar($v.varRet);
                varDecl.setAccessModifier(am);
                varDecl.setLine($v.varRet.getLine());
                $memberRet = varDecl;
            }
        )
    ;

accessModifier returns [AccessModifier accessModifierRet]
    :
        KW_PRIVATE { $accessModifierRet = AccessModifier.PRIVATE; }
    |
        KW_PUBLIC { $accessModifierRet = AccessModifier.PUBLIC; }
    ;

method_decl returns [Method methodRet]
    :
        t=type i=ID LPAREN a=arguments RPAREN b=block
        {
            $methodRet = new Method($t.typeRet, new Identifier($i.text), $a.parametersRet, $b.blockRet);
            $methodRet.setLine($i.line);
        }
    ;

arguments returns [List<Parameter> parametersRet]
    :
        { $parametersRet = new ArrayList<>(); }
        (p1=parameter { $parametersRet.add($p1.parameterRet); }
            (COMMA p2=parameter { $parametersRet.add($p2.parameterRet); })*)?
    ;

parameter returns [Parameter parameterRet]
@init { boolean isMut = false; }
    :
        (KW_MUT { isMut = true; })? t=type i=ID
        {
            $parameterRet = new Parameter(isMut, $t.typeRet, new Identifier($i.text));
            $parameterRet.setLine($i.line);
        }
    ;

type returns [Type typeRet]
    :
        i=ID { $typeRet = new UserDefinedType(new Identifier($i.text)); $typeRet.setLine($i.line); }
    |
        k=KW_INT { $typeRet = new PrimitiveType(PrimitiveType.Primitive.INT); $typeRet.setLine($k.line); }
    |
        k=KW_FLOAT { $typeRet = new PrimitiveType(PrimitiveType.Primitive.FLOAT); $typeRet.setLine($k.line); }
    |
        k=KW_DOUBLE { $typeRet = new PrimitiveType(PrimitiveType.Primitive.DOUBLE); $typeRet.setLine($k.line); }
    |
        k=KW_CHAR { $typeRet = new PrimitiveType(PrimitiveType.Primitive.CHAR); $typeRet.setLine($k.line); }
    |
        k=KW_VOID { $typeRet = new PrimitiveType(PrimitiveType.Primitive.VOID); $typeRet.setLine($k.line); }
    |
        k=KW_BOOL { $typeRet = new PrimitiveType(PrimitiveType.Primitive.BOOL); $typeRet.setLine($k.line); }
    ;

vardecl returns [Var varRet]
@init { boolean isMut = false; }
    :
        (KW_MUT { isMut = true; })?
        (c=cons { $varRet = new Var(isMut, $c.constructorCallRet); }
        | t=type { $varRet = new Var(isMut, $t.typeRet); })
        i=ID
        {
            $varRet.setName(new Identifier($i.text));
            $varRet.setLine($i.line);
        }
    ;

cons returns [ConstructorCall constructorCallRet]
@init { ArrayList<Expression> args = new ArrayList<>(); }
    :
        i=ID LPAREN
        (e1=expr { args.add($e1.expressionRet); }
            (COMMA e2=expr { args.add($e2.expressionRet); })*)?
        RPAREN
        {
            $constructorCallRet = new ConstructorCall(new Identifier($i.text));
            $constructorCallRet.setArguments(args);
            $constructorCallRet.setLine($i.line);
        }
    ;

block returns [Block blockRet]
    :
        { $blockRet = new Block(); }
        k=KW_BEGIN
        (s=st { $blockRet.addStatement($s.statementRet); })*
        KW_END
        { $blockRet.setLine($k.line); }
    ;

st returns [Statement statementRet]
    :
        b=block { $statementRet = $b.blockRet; }
    |
        vd=vardecl SEMI
        {
            $statementRet = new VarDeclStmt($vd.varRet);
            $statementRet.setLine($vd.varRet.getLine());
        }
    |
        v=vardecl ASSIGN e=expr SEMI
        {
            VarDeclStmt stmt = new VarDeclStmt($v.varRet);
            stmt.setInitial($e.expressionRet);
            stmt.setLine($v.varRet.getLine());
            $statementRet = stmt;
        }
    |
        mc=methodcall SEMI
        {
            $statementRet = new MethodCallStmt($mc.methodCallRet);
            $statementRet.setLine($mc.methodCallRet.getLine());
        }
    |
        ifs=ifStmt { $statementRet = $ifs.ifStmtRet; }
    |
        fs=forStmt { $statementRet = $fs.forStmtRet; }
    |
        ws=whileStmt { $statementRet = $ws.whileStmtRet; }
    |
        ds=doWhileStmt { $statementRet = $ds.whileStmtRet; }
    |
        as=assignStmt { $statementRet = $as.assignStmtRet; }
    |
        rs=returnStmt { $statementRet = $rs.returnStmtRet; }
    |
        is=inputStmt { $statementRet = $is.inputStmtRet; }
    |
        os=outputStmt { $statementRet = $os.outputStmtRet; }
    |
        js=jumpStmt SEMI { $statementRet = $js.jumpStmtRet; }
    ;

jumpStmt returns [JumpStmt jumpStmtRet]
    :
        kb=KW_BREAK { $jumpStmtRet = new BreakJump(); $jumpStmtRet.setLine($kb.line); }
    |
        kc=KW_CONTINUE { $jumpStmtRet = new ContinueJump(); $jumpStmtRet.setLine($kc.line); }
    ;

ifStmt returns [IfStmt ifStmtRet]
    :
        k=KW_IF LPAREN e=expr RPAREN s1=st
        {
            $ifStmtRet = new IfStmt($e.expressionRet, $s1.statementRet);
            $ifStmtRet.setLine($k.line);
        }
        (KW_ELSE s2=st { $ifStmtRet.setElseBranch($s2.statementRet); })?
    ;

forStmt returns [ForStmt forStmtRet]
    :
        k=KW_FOR
        {
            $forStmtRet = new ForStmt();
            $forStmtRet.setLine($k.line);
        }
        LPAREN
        (i1=initexpr { $forStmtRet.addInitializer($i1.initExprRet); }
            (COMMA i2=initexpr { $forStmtRet.addInitializer($i2.initExprRet); })*)?
        SEMI
        (c=expr { $forStmtRet.setCondition($c.expressionRet); })?
        SEMI
        (u1=updater { $forStmtRet.addUpdater($u1.updaterRet); }
            (COMMA u2=updater { $forStmtRet.addUpdater($u2.updaterRet); })*)?
        RPAREN
        body=st { $forStmtRet.setBody($body.statementRet); }
    ;

updater returns [AssignStmt updaterRet]
    :
        l=loc a=ASSIGN e=expr
        {
            $updaterRet = new AssignStmt($l.locationRet, $e.expressionRet);
            $updaterRet.setLine($a.line);
        }
    ;

whileStmt returns [WhileStmt whileStmtRet]
    :
        k=KW_WHILE LPAREN e=expr RPAREN s=st
        {
            $whileStmtRet = new WhileStmt($e.expressionRet, $s.statementRet);
            $whileStmtRet.setLine($k.line);
        }
    ;

doWhileStmt returns [WhileStmt whileStmtRet]
    :
        k=KW_DO s=st KW_WHILE LPAREN e=expr RPAREN SEMI
        {
            $whileStmtRet = new WhileStmt($e.expressionRet, $s.statementRet);
            $whileStmtRet.setLine($k.line);
        }
    ;

assignStmt returns [AssignStmt assignStmtRet]
    :
        l=loc a=ASSIGN e=expr SEMI
        {
            $assignStmtRet = new AssignStmt($l.locationRet, $e.expressionRet);
            $assignStmtRet.setLine($a.line);
        }
    ;

returnStmt returns [ReturnStmt returnStmtRet]
    :
        { $returnStmtRet = new ReturnStmt(); }
        k=KW_RETURN (e=expr { $returnStmtRet.setValue($e.expressionRet); })? SEMI
        { $returnStmtRet.setLine($k.line); }
    ;

inputStmt returns [InputStmt inputStmtRet]
    :
        k=KW_INPUT l=loc SEMI
        {
            $inputStmtRet = new InputStmt($l.locationRet);
            $inputStmtRet.setLine($k.line);
        }
    ;

outputStmt returns [OutputStmt outputStmtRet]
    :
        k=KW_OUTPUT e=expr SEMI
        {
            $outputStmtRet = new OutputStmt($e.expressionRet);
            $outputStmtRet.setLine($k.line);
        }
    ;

loc returns [Location locationRet]
@init { boolean hasThis = false; int thisLine = 0; }
    :
        t=KW_THIS { hasThis = true; thisLine = $t.line; }
        (DOT ids+=ID (DOT ids+=ID)*)?
        { $locationRet = makeLocation($ids, hasThis, thisLine); }
    |
        ids+=ID (DOT ids+=ID)*
        { $locationRet = makeLocation($ids, false, 0); }
    ;

simpleLoc returns [SimpleLoc simpleLocRet]
    :
        i=ID
        {
            $simpleLocRet = new SimpleLoc(new Identifier($i.text));
            $simpleLocRet.setLine($i.line);
        }
    ;

memberLoc returns [MemberLoc memberLocRet]
    :
        ids+=ID (DOT ids+=ID)+
        {
            $memberLocRet = (MemberLoc) makePlainLocation($ids);
        }
    ;

thisLoc returns [ThisLoc thisLocRet]
    :
        t=KW_THIS (DOT ids+=ID (DOT ids+=ID)*)?
        {
            $thisLocRet = new ThisLoc();
            $thisLocRet.setLine($t.line);
            if ($ids != null && !$ids.isEmpty()) {
                $thisLocRet.setLoc(makePlainLocation($ids));
            }
        }
    ;

methodcall returns [MethodCall methodCallRet]
@init { boolean hasThis = false; int thisLine = 0; ArrayList<Expression> args = new ArrayList<>(); }
    :
        (t=KW_THIS DOT { hasThis = true; thisLine = $t.line; })?
        ids+=ID (DOT ids+=ID)*
        LPAREN
        (e1=expr { args.add($e1.expressionRet); }
            (COMMA e2=expr { args.add($e2.expressionRet); })*)?
        RPAREN
        {
            List<Token> names = $ids;
            Token calleeToken = names.get(names.size() - 1);
            $methodCallRet = new MethodCall(new Identifier(calleeToken.getText()));
            $methodCallRet.setArguments(args);
            $methodCallRet.setLine(calleeToken.getLine());
            if (hasThis) {
                ThisLoc instance = new ThisLoc();
                instance.setLine(thisLine);
                if (names.size() > 1) {
                    instance.setLoc(makePlainLocation(names.subList(0, names.size() - 1)));
                }
                $methodCallRet.setInstance(instance);
            } else if (names.size() > 1) {
                $methodCallRet.setInstance(makePlainLocation(names.subList(0, names.size() - 1)));
            }
        }
    ;

expr returns [Expression expressionRet]
    : e=orExpr { $expressionRet = $e.expressionRet; }
    ;

orExpr returns [Expression expressionRet]
@init { Expression current = null; }
    : a=andExpr { current = $a.expressionRet; }
      (op=KW_OR b=andExpr { current = new BinaryExpression(current, $op.text, $b.expressionRet); current.setLine($op.line); })*
      { $expressionRet = current; }
    ;

andExpr returns [Expression expressionRet]
@init { Expression current = null; }
    : a=equalityExpr { current = $a.expressionRet; }
      (op=KW_AND b=equalityExpr { current = new BinaryExpression(current, $op.text, $b.expressionRet); current.setLine($op.line); })*
      { $expressionRet = current; }
    ;

equalityExpr returns [Expression expressionRet]
@init { Expression current = null; }
    : a=relationalExpr { current = $a.expressionRet; }
      (op=(EQUAL | NOT_EQUAL) b=relationalExpr { current = new BinaryExpression(current, $op.text, $b.expressionRet); current.setLine($op.line); })*
      { $expressionRet = current; }
    ;

relationalExpr returns [Expression expressionRet]
@init { Expression current = null; }
    : a=additiveExpr { current = $a.expressionRet; }
      (op=(LESS | GREATER | LESS_EQ | GREATER_EQ) b=additiveExpr { current = new BinaryExpression(current, $op.text, $b.expressionRet); current.setLine($op.line); })*
      { $expressionRet = current; }
    ;

additiveExpr returns [Expression expressionRet]
@init { Expression current = null; }
    : a=multiplicativeExpr { current = $a.expressionRet; }
      (op=(PLUS | MINUS) b=multiplicativeExpr { current = new BinaryExpression(current, $op.text, $b.expressionRet); current.setLine($op.line); })*
      { $expressionRet = current; }
    ;

multiplicativeExpr returns [Expression expressionRet]
@init { Expression current = null; }
    : a=unaryExpr { current = $a.expressionRet; }
      (op=(STAR | SLASH) b=unaryExpr { current = new BinaryExpression(current, $op.text, $b.expressionRet); current.setLine($op.line); })*
      { $expressionRet = current; }
    ;

unaryExpr returns [Expression expressionRet]
    : op=(MINUS | KW_NOT) e=unaryExpr
      {
          $expressionRet = new UnaryExpression($op.text, $e.expressionRet);
          $expressionRet.setLine($op.line);
      }
    |
      p=primaryExpr { $expressionRet = $p.expressionRet; }
    ;

primaryExpr returns [Expression expressionRet]
    :
        mc=methodcall { $expressionRet = $mc.methodCallRet; }
    |
        l=loc { $expressionRet = $l.locationRet; }
    |
        c=cons { $expressionRet = $c.constructorCallRet; }
    |
        lp=LPAREN e=expr RPAREN
        {
            $expressionRet = new ParanthesisExpr($e.expressionRet);
            $expressionRet.setLine($lp.line);
        }
    |
        i=CONSTINT
        {
            $expressionRet = new IntLiteral(Integer.parseInt($i.text));
            $expressionRet.setLine($i.line);
        }
    |
        f=CONSTFLOAT
        {
            $expressionRet = new FloatLiteral(Double.parseDouble($f.text));
            $expressionRet.setLine($f.line);
        }
    |
        d=CONSTDOUBLE
        {
            $expressionRet = new DoubleLiteral(Double.parseDouble($d.text));
            $expressionRet.setLine($d.line);
        }
    |
        ch=CONSTCHAR
        {
            $expressionRet = new CharLiteral(parseCharLiteral($ch.text));
            $expressionRet.setLine($ch.line);
        }
    |
        b=CONSTBOOL
        {
            $expressionRet = new BoolLiteral(Boolean.parseBoolean($b.text));
            $expressionRet.setLine($b.line);
        }
    ;

initexpr returns [Statement initExprRet]
    :
        v1=vardecl
        {
            $initExprRet = new VarDeclStmt($v1.varRet);
            $initExprRet.setLine($v1.varRet.getLine());
        }
    |
        v2=vardecl ASSIGN e2=expr
        {
            VarDeclStmt stmt = new VarDeclStmt($v2.varRet);
            stmt.setInitial($e2.expressionRet);
            stmt.setLine($v2.varRet.getLine());
            $initExprRet = stmt;
        }
    |
        l1=loc ASSIGN e1=expr
        {
            $initExprRet = new AssignStmt($l1.locationRet, $e1.expressionRet);
            $initExprRet.setLine($l1.locationRet.getLine());
        }
    ;

KW_MODULE   : 'module' ;
KW_STRUCT   : 'struct' ;
KW_INCLUDES : 'includes' ;
KW_BEGIN    : 'begin' ;
KW_END      : 'end' ;
KW_PUBLIC   : 'public' ;
KW_PRIVATE  : 'private' ;
KW_INT      : 'int' ;
KW_FLOAT    : 'float' ;
KW_DOUBLE   : 'double' ;
KW_CHAR     : 'char' ;
KW_VOID     : 'void' ;
KW_IF       : 'if' ;
KW_ELSE     : 'else' ;
KW_FOR      : 'for' ;
KW_WHILE    : 'while' ;
KW_DO       : 'do' ;
KW_RETURN   : 'return' ;
KW_INPUT    : 'input' ;
KW_OUTPUT   : 'output' ;
KW_THIS     : 'this' ;
KW_NOT      : 'not' ;
KW_AND      : 'and' ;
KW_OR       : 'or' ;
KW_MUT      : 'mut' ;
KW_BREAK    : 'break' ;
KW_CONTINUE : 'continue' ;
KW_BOOL     : 'bool' ;
CONSTBOOL   : 'true' | 'false' ;

SEMI        : ';' ;
COMMA       : ',' ;
LPAREN      : '(' ;
RPAREN      : ')' ;
LBRACK      : '[' ;
RBRACK      : ']' ;
ASSIGN      : '=' ;
DOT         : '.' ;
ARROW       : '->' ;
MINUS       : '-' ;
PLUS        : '+' ;
STAR        : '*' ;
SLASH       : '/' ;
AMPERSAND   : '&' ;
LESS        : '<' ;
GREATER     : '>' ;
LESS_EQ     : '<=' ;
GREATER_EQ  : '>=' ;
EQUAL       : '==' ;
NOT_EQUAL   : '!=' ;

CONSTDOUBLE : DIGIT+ DOT DIGIT+ EXPONENT SIGN? DIGIT+ ;
CONSTFLOAT  : DIGIT+ DOT DIGIT+ ;
CONSTINT    : DIGIT+ ;
CONSTCHAR   : '\'' (ESC | ~['\\\r\n]) '\'' ;

ID          : LETTER (LETTER | DIGIT | '_')* ;

fragment LETTER   : [a-zA-Z] ;
fragment DIGIT    : [0-9] ;
fragment EXPONENT : [eE] ;
fragment SIGN     : [+\-] ;
fragment ESC      : '\\' [ntr'\\] ;

WS          : [ \t\r\n]+ -> skip ;
MULTICOMMENT: '%%%' .*? '%%%' -> skip ;
COMMENT     : '%%' ~[\r\n]* -> skip ;
