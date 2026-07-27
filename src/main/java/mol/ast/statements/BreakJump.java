package mol.ast.statements;

import mol.visitor.IVisitor;

public class BreakJump extends JumpStmt {
    public BreakJump() {}

    @Override
    public <T> T accept(IVisitor<T> visitor) {
        return visitor.visit(this);
    }
}