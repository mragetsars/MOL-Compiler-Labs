import main.grammar.SimpleLangLexer;
import main.grammar.SimpleLangParser;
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

/** Parser-only command-line entry point for phase one. */
public final class SimpleLang {
    private SimpleLang() {}

    public static void main(String[] args) {
        int exitCode = run(args);
        if (exitCode != 0) {
            System.exit(exitCode);
        }
    }

    static int run(String[] args) {
        int sourceIndex = args.length > 0 && "--parse-only".equals(args[0]) ? 1 : 0;
        if (args.length - sourceIndex != 1) {
            System.err.println("Usage: java SimpleLang [--parse-only] <source.mol>");
            return 2;
        }
        try {
            List<String> errors = parse(Path.of(args[sourceIndex]));
            if (!errors.isEmpty()) {
                errors.forEach(System.err::println);
                return 1;
            }
            return 0;
        } catch (IOException exception) {
            System.err.println("I/O error: " + exception.getMessage());
            return 1;
        }
    }

    private static List<String> parse(Path source) throws IOException {
        CollectingErrorListener errors = new CollectingErrorListener();
        CharStream reader = CharStreams.fromPath(source);
        SimpleLangLexer lexer = new SimpleLangLexer(reader);
        lexer.removeErrorListeners();
        lexer.addErrorListener(errors);
        SimpleLangParser parser = new SimpleLangParser(new CommonTokenStream(lexer));
        parser.removeErrorListeners();
        parser.addErrorListener(errors);
        parser.program();
        return List.copyOf(errors.messages);
    }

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
