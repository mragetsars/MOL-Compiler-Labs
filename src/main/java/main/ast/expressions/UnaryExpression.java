package main.ast.expressions;

import main.ast.expressions.operators.UnaryOperator;
import main.visitor.IVisitor;

public class UnaryExpression extends Expression {
    private UnaryOperator operand;
    private Expression expression;

    public UnaryExpression(String operand, Expression expression) {
        this.operand = UnaryOperator.fromString(operand);
        this.expression = expression;
    }

    @Override
    public <T> T accept(IVisitor<T> visitor) {
        return visitor.visit(this);
    }

    public void setExpression(Expression expression) {
        this.expression = expression;
    }

    public Expression getExpression() {
        return expression;
    }

    public UnaryOperator getOperand() {
        return operand;
    }

    public void setOperand(UnaryOperator operand) {
        this.operand = operand;
    }
}
