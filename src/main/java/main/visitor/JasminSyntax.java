package main.visitor;

import java.util.Arrays;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Escapes JVM identifiers that Jasmin 2.4 tokenizes as directives, modifiers,
 * or opcodes. The assembler accepts a Unicode escape at the beginning of a
 * name and writes the decoded identifier into the class file.
 */
final class JasminSyntax {
    private static final Set<String> RESERVED_NAMES = Set.of(
            "aaload", "aastore", "abstract", "aconst_null", "aload", "aload_0", "aload_1", "aload_2",
            "aload_3", "aload_w", "anewarray", "annotation", "areturn", "arraylength", "astore", "astore_0",
            "astore_1", "astore_2", "astore_3", "astore_w", "athrow", "baload", "bastore", "bipush",
            "breakpoint", "bridge", "caload", "castore", "checkcast", "class", "d2f", "d2i",
            "d2l", "dadd", "daload", "dastore", "dcmpg", "dcmpl", "dconst_0", "dconst_1",
            "ddiv", "default", "dload", "dload_0", "dload_1", "dload_2", "dload_3", "dload_w",
            "dmul", "dneg", "drem", "dreturn", "dstore", "dstore_0", "dstore_1", "dstore_2",
            "dstore_3", "dstore_w", "dsub", "dup", "dup2", "dup2_x1", "dup2_x2", "dup_x1",
            "dup_x2", "enum", "f2d", "f2i", "f2l", "fadd", "faload", "fastore",
            "fcmpg", "fcmpl", "fconst_0", "fconst_1", "fconst_2", "fdiv", "field", "final",
            "fload", "fload_0", "fload_1", "fload_2", "fload_3", "fload_w", "fmul", "fneg",
            "fpstrict", "frem", "freturn", "from", "fstore", "fstore_0", "fstore_1", "fstore_2",
            "fstore_3", "fstore_w", "fsub", "getfield", "getstatic", "goto", "goto_w", "i2b",
            "i2c", "i2d", "i2f", "i2l", "i2s", "iadd", "iaload", "iand",
            "iastore", "iconst_0", "iconst_1", "iconst_2", "iconst_3", "iconst_4", "iconst_5", "iconst_m1",
            "idiv", "if_acmpeq", "if_acmpne", "if_icmpeq", "if_icmpge", "if_icmpgt", "if_icmple", "if_icmplt",
            "if_icmpne", "ifeq", "ifge", "ifgt", "ifle", "iflt", "ifne", "ifnonnull",
            "ifnull", "iinc", "iinc_w", "iload", "iload_0", "iload_1", "iload_2", "iload_3",
            "iload_w", "imul", "ineg", "inner", "instanceof", "int2byte", "int2char", "int2short",
            "interface", "invisible", "invisibleparam", "invokedynamic", "invokeinterface", "invokenonvirtual", "invokespecial", "invokestatic",
            "invokevirtual", "ior", "irem", "ireturn", "is", "ishl", "ishr", "istore",
            "istore_0", "istore_1", "istore_2", "istore_3", "istore_w", "isub", "iushr", "ixor",
            "jsr", "jsr_w", "l2d", "l2f", "l2i", "ladd", "laload", "land",
            "lastore", "lcmp", "lconst_0", "lconst_1", "ldc", "ldc2_w", "ldc_w", "ldiv",
            "lload", "lload_0", "lload_1", "lload_2", "lload_3", "lload_w", "lmul", "lneg",
            "locals", "lookupswitch", "lor", "lrem", "lreturn", "lshl", "lshr", "lstore",
            "lstore_0", "lstore_1", "lstore_2", "lstore_3", "lstore_w", "lsub", "lushr", "lxor",
            "method", "monitorenter", "monitorexit", "multianewarray", "native", "new", "newarray", "nop",
            "offset", "outer", "pop", "pop2", "private", "protected", "public", "putfield",
            "putstatic", "ret", "ret_w", "return", "saload", "sastore", "signature", "sipush",
            "stack", "static", "swap", "synchronized", "synthetic", "tableswitch", "to", "transient",
            "use", "using", "varargs", "visible", "visibleparam", "volatile"
    );

    private JasminSyntax() {
    }

    static String identifier(String name) {
        Objects.requireNonNull(name, "name");
        if (name.isEmpty() || !RESERVED_NAMES.contains(name)) {
            return name;
        }
        char first = name.charAt(0);
        return String.format("\\u%04x%s", (int) first, name.substring(1));
    }

    static String className(String internalName) {
        Objects.requireNonNull(internalName, "internalName");
        return Arrays.stream(internalName.split("/", -1))
                .map(JasminSyntax::identifier)
                .collect(Collectors.joining("/"));
    }

    static String memberReference(String owner, String member) {
        return className(owner) + "/" + identifier(member);
    }
}
