package mol.ast.statements;

import mol.ast.expressions.Expression;
import mol.visitor.IVisitor;

public class OutputStmt extends Statement {
    private Expression value;

    public OutputStmt(Expression value) {
        this.value = value;
    }

    @Override
    public <T> T accept(IVisitor<T> visitor) {
        return visitor.visit(this);
    }

    public Expression getValue() {
        return value;
    }

    public void setValue(Expression value) {
        this.value = value;
    }
}