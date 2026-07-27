package mol.ast.expressions.literals;

import mol.ast.expressions.Expression;
import mol.visitor.IVisitor;

public class BoolLiteral extends Expression {
    private boolean value;

    public BoolLiteral(boolean value) {
        this.value = value;
    }

    @Override
    public <T> T accept(IVisitor<T> visitor) {
        return visitor.visit(this);
    }

    public boolean getValue() { return value; }
    public void setValue(boolean value) { this.value = value; }
}
