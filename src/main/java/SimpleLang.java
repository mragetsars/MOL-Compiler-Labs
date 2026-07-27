import main.ast.core.Program;
import main.grammar.SimpleLangLexer;
import main.grammar.SimpleLangParser;
import main.visitor.PrintVisitor;
import org.antlr.v4.runtime.BaseErrorListener;
import org.antlr.v4.runtime.CharStream;
import org.antlr.v4.runtime.CharStreams;
import org.antlr.v4.runtime.CommonTokenStream;
import org.antlr.v4.runtime.RecognitionException;
import org.antlr.v4.runtime.Recognizer;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Parser and AST command-line entry point for phase two. */
public final class SimpleLang {
    private SimpleLang() {}

    public static void main(String[] args) {
        int exitCode = run(args);
        if (exitCode != 0) {
            System.exit(exitCode);
        }
    }

    static int run(String[] args) {
        String mode = args.length > 0 && args[0].startsWith("--") ? args[0] : "--print-ast";
        int sourceIndex = mode.equals("--print-ast") && (args.length == 1 || !args[0].startsWith("--")) ? 0 : 1;
        if (!(mode.equals("--parse-only") || mode.equals("--print-ast"))
                || args.length - sourceIndex != 1) {
            System.err.println("Usage: java SimpleLang [--parse-only|--print-ast] <source.mol>");
            return 2;
        }
        try {
            ParseResult result = parse(Path.of(args[sourceIndex]));
            if (!result.errors().isEmpty()) {
                result.errors().forEach(System.err::println);
                return 1;
            }
            if (mode.equals("--print-ast")) {
                new PrintVisitor().visit(result.program());
            }
            return 0;
        } catch (IOException exception) {
            System.err.println("I/O error: " + exception.getMessage());
            return 1;
        }
    }

    private static ParseResult parse(Path source) throws IOException {
        CollectingErrorListener errors = new CollectingErrorListener();
        CharStream reader = CharStreams.fromPath(source);
        SimpleLangLexer lexer = new SimpleLangLexer(reader);
        lexer.removeErrorListeners();
        lexer.addErrorListener(errors);
        SimpleLangParser parser = new SimpleLangParser(new CommonTokenStream(lexer));
        parser.removeErrorListeners();
        parser.addErrorListener(errors);
        Program program = parser.program().programRet;
        return new ParseResult(program, List.copyOf(errors.messages));
    }

    private record ParseResult(Program program, List<String> errors) {}

    private static final class CollectingErrorListener extends BaseErrorListener {
        private final List<String> messages = new ArrayList<>();

        @Override
        public void syntaxError(
                Recognizer<?, ?> recognizer,
                Object offendingSymbol,
                int line,
                int charPositionInLine,
                String message,
                RecognitionException exception) {
            messages.add("line " + line + ":" + charPositionInLine + " " + message);
        }
    }
}
