package mol.cli;

import mol.ast.core.Program;
import mol.grammar.SimpleLangLexer;
import mol.grammar.SimpleLangParser;
import mol.codegen.CodeGenerationException;
import mol.codegen.CodeGenerator;
import mol.visitor.PrintVisitor;
import mol.semantic.SemanticAnalyzer;
import org.antlr.v4.runtime.BaseErrorListener;
import org.antlr.v4.runtime.CharStream;
import org.antlr.v4.runtime.CharStreams;
import org.antlr.v4.runtime.CommonTokenStream;
import org.antlr.v4.runtime.RecognitionException;
import org.antlr.v4.runtime.Recognizer;

import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

/** Command-line entry point for the integrated MOL compiler. */
public final class MolCompiler {
    private MolCompiler() {}

    public static void main(String[] args) {
        int exitCode = run(args);
        if (exitCode != 0) {
            System.exit(exitCode);
        }
    }

    static int run(String[] args) {
        if (args.length == 0) {
            printUsage();
            return 2;
        }

        String mode = args[0].startsWith("--") ? args[0] : "--compile";
        int sourceIndex = args[0].startsWith("--") ? 1 : 0;
        int remaining = args.length - sourceIndex;
        if ((mode.equals("--compile") && (remaining < 1 || remaining > 2))
                || (!mode.equals("--compile") && remaining != 1)
                || !(mode.equals("--compile") || mode.equals("--parse-only")
                    || mode.equals("--print-ast") || mode.equals("--check"))) {
            printUsage();
            return 2;
        }

        Path source = Paths.get(args[sourceIndex]).toAbsolutePath().normalize();
        Path output = remaining == 2
                ? Paths.get(args[sourceIndex + 1]).toAbsolutePath().normalize()
                : Paths.get("build/generated/jasmin").toAbsolutePath().normalize();

        try {
            ParseResult result = parse(source);
            if (!result.errors().isEmpty()) {
                System.err.println("Compilation failed due to syntax errors:");
                result.errors().forEach(message -> System.err.println("  " + message));
                return 1;
            }
            if (mode.equals("--parse-only")) {
                return 0;
            }
            if (mode.equals("--print-ast")) {
                new PrintVisitor().visit(result.program());
                return 0;
            }

            SemanticAnalyzer analyzer = new SemanticAnalyzer(result.program());
            analyzer.analyze();
            List<String> diagnostics = analyzer.getDiagnosticMessages();
            if (mode.equals("--check")) {
                diagnostics.forEach(System.out::println);
            } else {
                diagnostics.forEach(System.err::println);
            }
            if (analyzer.hasErrors()) {
                return 1;
            }
            if (mode.equals("--check")) {
                return 0;
            }

            CodeGenerator generator = new CodeGenerator(output);
            generator.visit(result.program());
            System.out.println("Generated Jasmin files:");
            generator.getGeneratedFiles().forEach(file -> System.out.println("  " + file));
            return 0;
        } catch (IOException exception) {
            System.err.println("I/O error: " + exception.getMessage());
            return 1;
        } catch (CodeGenerationException exception) {
            System.err.println("Code generation error: " + exception.getMessage());
            return 1;
        } catch (RuntimeException exception) {
            System.err.println("Compiler failure: " + exception.getMessage());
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

    private static void printUsage() {
        System.err.println("Usage: java mol.cli.MolCompiler [--parse-only|--print-ast|--check] <source.mol>");
        System.err.println("   or: java mol.cli.MolCompiler <source.mol> [output-directory]");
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
