package mol.ast.types;

import mol.ast.core.Node;
import mol.visitor.IVisitor;

public class Identifier extends Node {
    private String name;

    public Identifier(String name) {
        this.name = name;
    }

    @Override
    public <T> T accept(IVisitor<T> visitor) {
        return visitor.visit(this);
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }
}
