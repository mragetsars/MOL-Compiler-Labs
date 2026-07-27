# Architecture

## System boundary

The repository implements a batch compiler for MOL source files. Its supported operational boundary starts with a local UTF-8 `.mol` file and ends with one or more Jasmin `.j` files. When an external Jasmin assembler is available, helper scripts continue the flow to JVM `.class` files and program execution.

The compiler does not expose a network service, plugin API, language server, or persistent database.

## Component model

### Grammar and generated parser

`src/main/antlr/SimpleLang.g4` is the authoritative grammar. Embedded actions construct the typed AST during parsing. `scripts/generate_parser.sh` invokes ANTLR 4.13.1 and writes generated Java sources to `build/generated-src/antlr`.

Generated sources are build artifacts. They are deleted by `make clean`, regenerated on every build, and excluded from Git.

### Command-line orchestration

`mol.cli.MolCompiler` is the only public execution entry point. It supports four modes:

| Mode | Behavior |
| --- | --- |
| `--parse-only` | Parse and report syntax diagnostics without further analysis. |
| `--print-ast` | Parse and print the assignment-defined AST summary. |
| `--check` | Parse and perform semantic analysis without generating code. |
| default compile mode | Parse, analyze, and generate Jasmin transactionally. |

The entry point owns input-path normalization, syntax diagnostic collection, stage ordering, exit codes, and user-facing failure reporting.

## Abstract syntax tree

The AST is grouped by responsibility:

```text
mol.ast
├── core            Program and base node metadata
├── declarations    Modules, structs, methods, fields, parameters, and top-level wrappers
├── statements      Blocks, declarations, assignments, control flow, I/O, calls, and returns
├── expressions     Operators, calls, constructors, locations, and literals
└── types           Primitive types, user-defined types, identifiers, and access modifiers
```

Every node participates in the visitor contract defined by `mol.visitor.IVisitor` and `mol.visitor.Visitor`.

## Semantic analysis

`mol.semantic.SemanticAnalyzer` performs several passes over the AST:

1. Collect module and struct declarations.
2. Register fields, method signatures, include relations, and type references.
3. Compute method summaries used for object-field initialization effects.
4. Analyze scopes, names, access control, mutability, calls, assignments, conditions, and returns.
5. Track definite initialization through blocks, branches, and loops.
6. Resolve numeric and reference conversions and choose the lowest-cost compatible overload.
7. Compute reachability from `Main.main` and report unreachable declarations.

Diagnostics retain source line information supplied by AST nodes. Errors block code generation. Warnings are reported but do not invalidate compilation.

### Definite-initialization model

Local-variable state is copied for each control-flow branch. At an `if/else` join, a variable is definitely initialized only when both reachable branches initialize it. Assignments inside a loop do not establish initialization after the loop because the loop body may execute zero times.

Object-field initialization is tracked separately for `this` and local object references. Constructor arguments and summarized method effects update the relevant field state.

## Code generation

The code-generation package separates program indexing from instruction emission:

- `ProgramModel` builds a stable index of classes, fields, methods, visibility, include relationships, and overload candidates.
- `JvmType` maps MOL types to JVM descriptors, slot widths, loads, stores, returns, and conversion instructions.
- `JasminSyntax` encodes identifiers that would otherwise conflict with Jasmin syntax.
- `CodeGenerator` emits classes, fields, constructors, methods, control flow, expressions, calls, and the JVM entry-point wrapper.

### Include lowering

The JVM supports one class superclass. The compiler therefore maps the first included module to `.super`. Additional included modules are represented as private delegate fields, initialized by generated constructors, and exposed through bridge methods when resolution is unambiguous.

### Transactional output

Code generation writes to a temporary sibling directory. Only after all classes are generated successfully are old `.j` files removed and the new files moved into the requested output directory. Unrelated files in that directory are preserved. A failed compilation therefore cannot partially replace a previously valid generated program.

## External tools

- ANTLR 4.13.1 generates and supplies the lexer/parser runtime.
- Jasmin assembles generated `.j` files into JVM class files.
- `javap` independently reads generated class files during verification.
- The Java launcher executes `Main` with bytecode verification enabled.

External binaries are stored under ignored `.tools/` and are not part of the tracked source tree.
