package main.visitor;

import main.ast.core.Program;
import main.ast.declarations.Method;
import main.ast.declarations.MethodDecl;
import main.ast.declarations.Module;
import main.ast.declarations.ModuleDecl;
import main.ast.declarations.Parameter;
import main.ast.declarations.Struct;
import main.ast.declarations.StructDecl;
import main.ast.declarations.Var;
import main.ast.declarations.VarDecl;
import main.ast.expressions.BinaryExpression;
import main.ast.expressions.ConstantExpression;
import main.ast.expressions.ConstructorCall;
import main.ast.expressions.MemberLoc;
import main.ast.expressions.MethodCall;
import main.ast.expressions.MethodCallLoc;
import main.ast.expressions.ParanthesisExpr;
import main.ast.expressions.SimpleLoc;
import main.ast.expressions.ThisLoc;
import main.ast.expressions.UnaryExpression;
import main.ast.expressions.UnaryOpExpr;
import main.ast.expressions.literals.BoolLiteral;
import main.ast.expressions.literals.CharLiteral;
import main.ast.expressions.literals.DoubleLiteral;
import main.ast.expressions.literals.FloatLiteral;
import main.ast.expressions.literals.IntLiteral;
import main.ast.statements.AssignStmt;
import main.ast.statements.Block;
import main.ast.statements.BreakJump;
import main.ast.statements.ContinueJump;
import main.ast.statements.ForStmt;
import main.ast.statements.IfStmt;
import main.ast.statements.InputStmt;
import main.ast.statements.MethodCallStmt;
import main.ast.statements.OutputStmt;
import main.ast.statements.ReturnStmt;
import main.ast.statements.VarDeclStmt;
import main.ast.statements.WhileStmt;
import main.ast.types.Identifier;
import main.ast.types.PrimitiveType;
import main.ast.types.UserDefinedType;

public abstract class Visitor<T> implements IVisitor<T> {
    @Override public T visit(Program program) { return null; }
    @Override public T visit(Module module) { return null; }
    @Override public T visit(ModuleDecl moduleDecl) { return null; }
    @Override public T visit(Struct struct) { return null; }
    @Override public T visit(StructDecl structDecl) { return null; }
    @Override public T visit(Method method) { return null; }
    @Override public T visit(MethodDecl methodDecl) { return null; }
    @Override public T visit(Parameter parameter) { return null; }
    @Override public T visit(Var var) { return null; }
    @Override public T visit(VarDecl varDecl) { return null; }
    @Override public T visit(Block block) { return null; }
    @Override public T visit(VarDeclStmt varDeclStmt) { return null; }
    @Override public T visit(AssignStmt assignStmt) { return null; }
    @Override public T visit(MethodCallStmt methodCallStmt) { return null; }
    @Override public T visit(ReturnStmt returnStmt) { return null; }
    @Override public T visit(IfStmt ifStmt) { return null; }
    @Override public T visit(ForStmt forStmt) { return null; }
    @Override public T visit(WhileStmt whileStmt) { return null; }
    @Override public T visit(BreakJump breakJump) { return null; }
    @Override public T visit(ContinueJump continueJump) { return null; }
    @Override public T visit(InputStmt inputStmt) { return null; }
    @Override public T visit(OutputStmt outputStmt) { return null; }
    @Override public T visit(MethodCall methodCall) { return null; }
    @Override public T visit(ConstructorCall constructorCall) { return null; }
    @Override public T visit(SimpleLoc simpleLoc) { return null; }
    @Override public T visit(MemberLoc memberLoc) { return null; }
    @Override public T visit(ThisLoc thisLoc) { return null; }
    @Override public T visit(MethodCallLoc methodCallLoc) { return null; }
    @Override public T visit(ParanthesisExpr paranthesisExpr) { return null; }
    @Override public T visit(UnaryOpExpr unaryOpExpr) { return null; }
    @Override public T visit(BinaryExpression binaryExpression) { return null; }
    @Override public T visit(IntLiteral intLiteral) { return null; }
    @Override public T visit(FloatLiteral floatLiteral) { return null; }
    @Override public T visit(DoubleLiteral doubleLiteral) { return null; }
    @Override public T visit(CharLiteral charLiteral) { return null; }
    @Override public T visit(BoolLiteral boolLiteral) { return null; }
    @Override public T visit(Identifier identifier) { return null; }
    @Override public T visit(PrimitiveType primitiveType) { return null; }
    @Override public T visit(UnaryExpression unaryExpression) { return null; }
    @Override public T visit(ConstantExpression constantExpression) { return null; }
    @Override public T visit(UserDefinedType userDefinedType) { return null; }
}
