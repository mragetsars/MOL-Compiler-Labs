# Compiler pipeline

## Stage sequence

```mermaid
flowchart TD
    A[MOL source file] --> B[ANTLR lexer]
    B --> C[ANTLR parser]
    C --> D[Typed AST]
    D --> E[Semantic analyzer]
    E -->|errors| F[Diagnostics and nonzero exit]
    E -->|valid| G[Program model]
    G --> H[Jasmin code generator]
    H --> I[Transactional .j output]
    I --> J[Jasmin assembler]
    J --> K[JVM .class files]
    K --> L[javap inspection]
    K --> M[java -verify execution]
```

## Parsing

The lexer and parser share a collecting error listener. The compiler completes the parse to provide stable syntax reporting, but no semantic or code-generation stage begins when lexical or syntax errors were recorded.

The grammar directly creates AST nodes. This design matches the original assignments and avoids a second parse-tree-to-AST traversal, at the cost of coupling grammar actions to AST constructors.

## Semantic gate

Semantic analysis is a mandatory gate in the integrated compiler. The phase-four historical tag can be inspected to see the earlier code generator in isolation, but `main` never emits Jasmin for a program containing semantic errors.

The gate performs:

- duplicate and undeclared-name detection;
- private-member access checks;
- local and field mutability checks;
- primitive and user-defined type validation;
- numeric and reference assignment compatibility;
- method and constructor argument validation;
- overload selection by conversion cost;
- return-path and condition checks;
- definite initialization across branches and loops;
- reachability diagnostics.

## Program modeling

Before instruction emission, `ProgramModel` indexes every generated JVM class. This provides deterministic lookup for:

- class ownership and superclass selection;
- primary and additional includes;
- inherited and declared fields;
- method signatures and visibility;
- override compatibility;
- overload resolution;
- generated constructors and bridge methods.

This model is independent of the semantic analyzer's internal symbols. The two layers intentionally validate different boundaries: semantic correctness at the language level and representability at the JVM/Jasmin level.

## Jasmin generation

For each MOL module or struct, code generation produces one `.j` file. The generator emits:

- class and superclass directives;
- fields and descriptors;
- default and field-based constructors;
- optional delegate fields for additional includes;
- instance methods and the static JVM `main(String[])` wrapper;
- scoped local-slot allocation, with two slots for `double`;
- typed load, store, conversion, comparison, invocation, and return instructions;
- labels for control flow and short-circuit logic;
- scanner initialization and typed input operations;
- print-stream invocations for output.

The assignment-prescribed limits are emitted as:

```jasmin
.limit stack 128
.limit locals 128
```

## Assembly and verification

`scripts/assemble.sh` invokes the external Jasmin assembler in the generated-output directory. The regression runner then checks that every `.j` produced a corresponding `.class`, reads each class with `javap -c -l`, and executes `Main` using:

```bash
java -verify -cp <generated-directory> Main
```

Program output is normalized only for line endings and trailing whitespace before comparison with golden files.

## Failure behavior

| Failure stage | Output behavior |
| --- | --- |
| Lexing or parsing | Syntax diagnostics; no semantic analysis or output replacement. |
| Semantic analysis | Language diagnostics; no code generation. |
| Program modeling or emission | Code-generation diagnostic; previous valid `.j` files remain unchanged. |
| Assembly | Nonzero helper-script exit; generated `.j` files remain available for inspection. |
| JVM verification or runtime comparison | Verification suite fails and identifies the affected scenario. |
