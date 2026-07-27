package main.visitor;

import main.ast.types.PrimitiveType;
import main.ast.types.Type;
import main.ast.types.UserDefinedType;

import java.util.Objects;

/** JVM-level representation of a SimpleLang type. */
final class JvmType {
    enum Kind { INT, FLOAT, DOUBLE, CHAR, BOOL, VOID, REFERENCE }

    static final JvmType INT = new JvmType(Kind.INT, null);
    static final JvmType FLOAT = new JvmType(Kind.FLOAT, null);
    static final JvmType DOUBLE = new JvmType(Kind.DOUBLE, null);
    static final JvmType CHAR = new JvmType(Kind.CHAR, null);
    static final JvmType BOOL = new JvmType(Kind.BOOL, null);
    static final JvmType VOID = new JvmType(Kind.VOID, null);

    private final Kind kind;
    private final String className;

    private JvmType(Kind kind, String className) {
        this.kind = Objects.requireNonNull(kind, "kind");
        this.className = className;
    }

    static JvmType reference(String className) {
        if (className == null || className.isBlank()) {
            throw new IllegalArgumentException("Reference class name cannot be blank");
        }
        return new JvmType(Kind.REFERENCE, className.replace('.', '/'));
    }

    static JvmType fromAst(Type type) {
        if (type instanceof PrimitiveType primitiveType) {
            return switch (primitiveType.getPrimitive()) {
                case INT -> INT;
                case FLOAT -> FLOAT;
                case DOUBLE -> DOUBLE;
                case CHAR -> CHAR;
                case BOOL -> BOOL;
                case VOID -> VOID;
            };
        }
        if (type instanceof UserDefinedType userDefinedType) {
            return reference(userDefinedType.getId().getName());
        }
        throw new CodeGenerationException(type, "Unsupported type node: " + type.getClass().getSimpleName());
    }

    Kind kind() {
        return kind;
    }

    String className() {
        if (!isReference()) {
            throw new IllegalStateException("Primitive type has no class name: " + this);
        }
        return className;
    }

    boolean isReference() {
        return kind == Kind.REFERENCE;
    }

    boolean isVoid() {
        return kind == Kind.VOID;
    }

    boolean isIntLike() {
        return kind == Kind.INT || kind == Kind.CHAR || kind == Kind.BOOL;
    }

    boolean isNumeric() {
        return kind == Kind.INT || kind == Kind.CHAR || kind == Kind.FLOAT || kind == Kind.DOUBLE;
    }

    int slotWidth() {
        return kind == Kind.DOUBLE ? 2 : 1;
    }

    String descriptor() {
        return switch (kind) {
            case INT -> "I";
            case FLOAT -> "F";
            case DOUBLE -> "D";
            case CHAR -> "C";
            case BOOL -> "Z";
            case VOID -> "V";
            case REFERENCE -> "L" + className + ";";
        };
    }

    String loadOpcode() {
        return switch (kind) {
            case INT, CHAR, BOOL -> "iload";
            case FLOAT -> "fload";
            case DOUBLE -> "dload";
            case REFERENCE -> "aload";
            case VOID -> throw new IllegalStateException("void cannot be loaded");
        };
    }

    String storeOpcode() {
        return switch (kind) {
            case INT, CHAR, BOOL -> "istore";
            case FLOAT -> "fstore";
            case DOUBLE -> "dstore";
            case REFERENCE -> "astore";
            case VOID -> throw new IllegalStateException("void cannot be stored");
        };
    }

    String returnOpcode() {
        return switch (kind) {
            case INT, CHAR, BOOL -> "ireturn";
            case FLOAT -> "freturn";
            case DOUBLE -> "dreturn";
            case REFERENCE -> "areturn";
            case VOID -> "return";
        };
    }

    String defaultValueOpcode() {
        return switch (kind) {
            case INT, CHAR -> "ldc 0";
            case BOOL -> "ldc 0";
            case FLOAT -> "ldc 0.0";
            case DOUBLE -> "ldc2_w 0.0";
            case REFERENCE -> "aconst_null";
            case VOID -> throw new IllegalStateException("void has no value");
        };
    }

    String printlnDescriptor() {
        return switch (kind) {
            case INT -> "(I)V";
            case FLOAT -> "(F)V";
            case DOUBLE -> "(D)V";
            case CHAR -> "(C)V";
            case BOOL -> "(Z)V";
            case REFERENCE -> "(Ljava/lang/Object;)V";
            case VOID -> throw new IllegalStateException("void cannot be printed");
        };
    }

    @Override
    public boolean equals(Object object) {
        if (this == object) {
            return true;
        }
        if (!(object instanceof JvmType other)) {
            return false;
        }
        return kind == other.kind && Objects.equals(className, other.className);
    }

    @Override
    public int hashCode() {
        return Objects.hash(kind, className);
    }

    @Override
    public String toString() {
        return isReference() ? className : kind.name().toLowerCase();
    }
}
