package mol.ast.types;

import mol.visitor.IVisitor;

public class UserDefinedType extends Type {
    private Identifier id;

    public UserDefinedType(Identifier id) {
        this.id = id;
    }

    @Override
    public <T> T accept(IVisitor<T> visitor) {
        return visitor.visit(this);
    }

    public Identifier getId() {
        return id;
    }

    public void setId(Identifier id) {
        this.id = id;
    }

    @Override
    public String getStr() {
        return id.getName();
    }
}
