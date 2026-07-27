package mol.ast.expressions.literals;

import mol.ast.expressions.Expression;
import mol.visitor.IVisitor;

public class DoubleLiteral extends Expression {
    private double value;

    public DoubleLiteral(double value) {
        this.value = value;
    }

    @Override
    public <T> T accept(IVisitor<T> visitor) {
        return visitor.visit(this);
    }

    public double getValue() { return value; }
    public void setValue(double value) { this.value = value; }
}
