package mol.ast.statements;

import mol.ast.expressions.Expression;
import mol.visitor.IVisitor;

public class ReturnStmt extends Statement {
    private  Expression value;

    public ReturnStmt() {}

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