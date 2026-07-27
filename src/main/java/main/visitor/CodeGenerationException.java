package main.visitor;

import main.ast.core.Node;

/**
 * Raised when a syntactically valid SimpleLang program cannot be translated to
 * valid JVM bytecode.
 */
public final class CodeGenerationException extends RuntimeException {
    private static final long serialVersionUID = 1L;
    public CodeGenerationException(String message) {
        super(message);
    }

    public CodeGenerationException(Node node, String message) {
        super(format(node, message));
    }

    public CodeGenerationException(String message, Throwable cause) {
        super(message, cause);
    }

    private static String format(Node node, String message) {
        if (node == null || node.getLine() <= 0) {
            return message;
        }
        return "line " + node.getLine() + ": " + message;
    }
}
