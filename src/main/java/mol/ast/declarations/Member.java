package mol.ast.declarations;

import mol.ast.core.Node;
import mol.ast.types.AccessModifier;

public abstract class Member extends Node {
    private AccessModifier accessModifier;

    public Member() {}

    public AccessModifier getAccessModifier() {
        return accessModifier;
    }

    public void setAccessModifier(AccessModifier accessModifier) {
        this.accessModifier = accessModifier;
    }
}