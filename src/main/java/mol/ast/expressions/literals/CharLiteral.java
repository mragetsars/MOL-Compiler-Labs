package mol.ast.expressions.literals;

import mol.ast.expressions.Expression;
import mol.visitor.IVisitor;

public class CharLiteral extends Expression {
    private char value;

    public CharLiteral(char value) {
        this.value = value;
    }

    @Override
    public <T> T accept(IVisitor<T> visitor) {
        return visitor.visit(this);
    }

    public char getValue() { return value; }
    public void setValue(char value) { this.value = value; }
}
