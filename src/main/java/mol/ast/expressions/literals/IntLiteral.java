package mol.ast.expressions.literals;

import mol.ast.expressions.Expression;
import mol.visitor.IVisitor;

public class IntLiteral extends Expression {
    private int value;

    public IntLiteral(int value) {
        this.value = value;
    }

    @Override
    public <T> T accept(IVisitor<T> visitor) {
        return visitor.visit(this);
    }

    public int getValue() { return value; }
    public void setValue(int value) { this.value = value; }
}
