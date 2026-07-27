# MOL Compiler Labs

> Compiler Design – University of Tehran – Department of Electrical & Computer Engineering

![Language](https://img.shields.io/badge/Language-Java%2017%2B-blue) ![Tool](https://img.shields.io/badge/Tool-ANTLR%204.13.1%20%7C%20Jasmin-orange) ![Status](https://img.shields.io/badge/Status-Completed%20with%20Limitations-yellow) [![CI](https://github.com/mragetsars/MOL-Compiler-Labs/actions/workflows/ci.yml/badge.svg)](https://github.com/mragetsars/MOL-Compiler-Labs/actions/workflows/ci.yml)

## Overview

This repository contains **MOL Compiler Labs**, a cumulative Java implementation of a compiler for the MOL object-oriented language, built with ANTLR and targeting the JVM through Jasmin assembly. This project was developed through the *First, Second, Third, and Fourth Computer Assignments* for the *Compiler Design* course at the University of Tehran.

The `main` branch contains the integrated compiler rather than four duplicated source trees. Historical completion points are preserved as annotated Git tags, so each assignment can be inspected independently without making the current codebase ambiguous. The final pipeline rejects syntax and semantic errors before any output is committed, then generates one JVM class per MOL `module` or `struct`.

The implementation has been validated with golden-output tests, negative diagnostic cases, Jasmin assembly, `javap`, JVM bytecode verification, and runtime-output comparisons. It is an educational compiler and is not presented as a production language toolchain.

## Objectives

- Define and parse the MOL language with a single authoritative ANTLR grammar.
- Construct a typed AST for declarations, statements, expressions, locations, and user-defined types.
- Detect declaration, visibility, initialization, mutability, call-resolution, and type errors.
- Generate valid Jasmin for primitive operations, control flow, methods, fields, objects, and module inclusion.
- Preserve the four assignment milestones through verifiable Git history and annotated tags.
- Provide repeatable build, test, and end-to-end verification commands from the repository root.

## Compiler pipeline

```text
MOL source (.mol)
    ↓
ANTLR lexer and parser
    ↓
Typed abstract syntax tree
    ↓
Semantic analysis
    ├── declaration and scope checks
    ├── access and mutability checks
    ├── definite-initialization analysis
    ├── type and overload resolution
    └── reachability diagnostics
    ↓
Jasmin code generation
    ↓
Jasmin assembler
    ↓
JVM class files
    ↓
java -verify and program execution
```

A detailed component and data-flow description is available in [`docs/architecture.md`](docs/architecture.md) and [`docs/compiler-pipeline.md`](docs/compiler-pipeline.md).

## Language and compiler features

- Primitive types: `int`, `float`, `double`, `char`, `bool`, and `void`.
- User-defined `module` and `struct` declarations.
- Public and private fields and methods.
- Mutable and immutable variables and fields.
- Local scopes, parameters, object construction, `this`, and nested member access.
- Arithmetic, comparison, equality, logical, and unary operators.
- Short-circuit `and` and `or` evaluation.
- `if/else`, `for`, `while`, `break`, `continue`, `input`, `output`, and `return`.
- Method overloading with numeric and reference conversion costs.
- Primary module inheritance and composition-backed additional includes.
- Transactional Jasmin output: failed compilation does not overwrite a previous valid result.
- Escaping of identifiers that conflict with Jasmin directives, modifiers, or opcodes.

## Architecture

The compiler uses one canonical source tree:

- `mol.cli` owns argument validation, parsing orchestration, diagnostic routing, and pipeline control.
- `mol.ast` contains the syntax tree assembled by actions in the ANTLR grammar.
- `mol.visitor` defines the visitor contract and the assignment AST-summary visitor.
- `mol.semantic` performs multi-pass semantic analysis and definite-initialization tracking.
- `mol.codegen` indexes program declarations and emits JVM-oriented Jasmin assembly.

Generated ANTLR Java sources are written to `build/generated-src/antlr` and are never edited or committed.

## Development phases

| Tag | Scope | Primary result |
| --- | --- | --- |
| `phase-1-parser` | Lexer and parser | Five supplied syntax cases parse successfully. |
| `phase-2-ast` | AST and visitor infrastructure | Eight AST golden-output cases pass byte-for-byte. |
| `phase-3-semantic-analysis` | Name, type, initialization, and reachability analysis | Twelve supplied semantic cases match their expected diagnostics. |
| `phase-4-code-generation` | Jasmin/JVM generation | Eleven original positive and fourteen negative scenarios pass, including JVM runtime verification. |
| `integrated-compiler` | Unified production branch | Semantic analysis gates code generation and permanent regressions cover discovered edge cases. |

Inspect a historical phase without modifying `main`:

```bash
git switch --detach phase-3-semantic-analysis
```

Return to the integrated compiler:

```bash
git switch main
```

See [`docs/phase-history.md`](docs/phase-history.md) for the evolution and validation boundary of each phase.

## Repository structure

```text
MOL-Compiler-Labs/
├── src/
│   └── main/
│       ├── antlr/
│       │   └── SimpleLang.g4          # Authoritative MOL grammar and AST-construction actions
│       └── java/mol/
│           ├── cli/
│           │   └── MolCompiler.java   # Parse, inspect, check, and compile command-line entry point
│           ├── ast/                   # Typed declarations, statements, expressions, and types
│           ├── semantic/
│           │   └── SemanticAnalyzer.java # Multi-pass name/type/initialization/reachability analysis
│           ├── codegen/
│           │   ├── CodeGenerator.java # Transactional Jasmin emission
│           │   ├── ProgramModel.java  # Class, field, method, and include index
│           │   ├── JvmType.java       # JVM descriptors, slot widths, and opcode selection
│           │   └── JasminSyntax.java  # Safe encoding of Jasmin-conflicting identifiers
│           └── visitor/               # AST visitor API and assignment summary visitor
├── tests/
│   ├── ast/                           # Eight AST inputs and exact expected summaries
│   ├── semantic/                      # Name-analysis and type-analysis diagnostic fixtures
│   ├── codegen/                       # Valid programs, invalid programs, golden runtime output, and runner
│   └── regression/                    # Permanent cases for corrected semantic edge conditions
├── examples/
│   └── sample.mol                     # End-to-end module inclusion and method-dispatch example
├── docs/
│   ├── phases/                        # Scope, result, and limitations of each assignment milestone
│   ├── reports/                       # Reproducible validation evidence
│   ├── architecture.md                # Component responsibilities and interfaces
│   ├── compiler-pipeline.md           # Detailed source-to-bytecode processing flow
│   ├── phase-history.md               # Tag-based project evolution
│   ├── testing.md                     # Fast checks, full verification, and success criteria
│   ├── limitations.md                 # Known language and implementation constraints
│   └── NOTICE.md                      # Third-party tools and redistribution boundaries
├── scripts/
│   ├── setup.sh                       # Tool validation and checksum-verified ANTLR setup
│   ├── generate_parser.sh             # Generated lexer/parser production
│   ├── build.sh                       # Strict Java compilation and executable JAR packaging
│   ├── compile.sh                     # MOL-to-Jasmin compilation helper
│   ├── assemble.sh                    # Jasmin-to-class assembly helper
│   ├── run.sh                         # Compile, assemble, verify, and execute helper
│   ├── test.sh                        # Fast and available integration test entry point
│   ├── verify.sh                      # Full verification requiring Jasmin
│   ├── lint.sh                        # Shell, Python, whitespace, and javac checks
│   └── clean.sh                       # Safe removal of generated outputs
├── .github/workflows/ci.yml           # Clean-environment build and fast regression workflow
├── Makefile                           # Stable user-facing task interface
├── .gitignore                         # Generated output, tools, caches, and IDE exclusions
├── .gitattributes                     # Text normalization and binary-file handling
├── .editorconfig                      # Shared formatting defaults
└── README.md                          # Project overview and operational entry point
```

## Getting started

### Prerequisites

- JDK 17 or newer; JDK 21 is the primary verified environment.
- Python 3.10 or newer for the regression runner.
- A POSIX shell environment such as Linux, macOS, WSL, or Git Bash.
- `curl` or `wget` when ANTLR is not already available locally.
- A compatible `jasmin.jar` for full JVM assembly and runtime verification.

### Setup

```bash
git clone https://github.com/mragetsars/MOL-Compiler-Labs.git
cd MOL-Compiler-Labs
make setup
```

`make setup` downloads ANTLR 4.13.1 into the ignored `.tools/` directory and verifies its SHA-256 checksum. Jasmin is intentionally not tracked in Git. Place the course-provided assembler at `.tools/jasmin.jar`, or copy it during setup:

```bash
JASMIN_SOURCE=/path/to/jasmin.jar make setup
```

### Build

```bash
make build
```

Generated outputs:

```text
build/classes/          Compiled compiler classes
build/mol-compiler.jar  Executable compiler JAR
```

### Run

Execute the complete pipeline for the supplied example:

```bash
make run FILE=examples/sample.mol
```

Expected output:

```text
20
20
```

## Command-line usage

Validate syntax only:

```bash
make parse FILE=examples/sample.mol
```

Print the phase-two AST summary:

```bash
make ast FILE=tests/ast/cases/sample1.mol
```

Run semantic analysis without generating Jasmin:

```bash
make check FILE=examples/sample.mol
```

Generate Jasmin into a selected directory:

```bash
make compile FILE=examples/sample.mol OUT=build/example
```

Use the executable JAR directly:

```bash
make build
java -jar build/mol-compiler.jar examples/sample.mol build/example
```

## Verification and testing

### Fast and available checks

```bash
make test
```

This command always performs AST comparison, semantic diagnostic comparison, strict Java compilation, positive Jasmin generation checks, negative diagnostic checks, and output transactionality checks. When `.tools/jasmin.jar` exists, it also performs assembly, `javap`, JVM verification, and runtime comparison.

### Full verification

```bash
make verify
```

Full verification requires Jasmin and fails rather than skipping JVM integration. Success ends with:

```text
ALL AVAILABLE TESTS PASSED
```

### Static and build checks

```bash
make lint
```

The command validates shell syntax, Python syntax, whitespace, generated-parser compatibility, and all actionable `javac -Xlint:all` diagnostics.

Detailed test categories and expected success criteria are documented in [`docs/testing.md`](docs/testing.md).

## Results

The following results are **verified** from a clean generated-output state on July 27, 2026:

| Verification category | Result |
| --- | ---: |
| AST golden-output cases | 8 passed |
| Supplied semantic diagnostic cases | 12 passed |
| Integrated positive generation cases | 12 passed |
| Integrated negative diagnostic cases | 18 passed |
| Output transactionality and stale-file cleanup | Passed |
| Jasmin assembly and expected class-file creation | 12 passed |
| `javap` class-file inspection | 12 passed |
| JVM `-verify` and runtime golden-output cases | 12 passed |

The exact environment, dependency hashes, and verification procedure are recorded in [`docs/reports/validation-report.md`](docs/reports/validation-report.md).

## Limitations and reproducibility

- The compiler targets course-level MOL programs rather than a formally versioned language specification.
- JVM class inheritance supports one primary included module; additional includes are implemented with composition and generated bridge methods.
- Cyclic include graphs are rejected by the code generator.
- Stack and local-variable limits are conservatively fixed at `128`, following the phase-four assignment requirements.
- No optimization pipeline, SSA representation, garbage-collection customization, or incremental compilation is implemented.
- Generated classes contain limited source-level debugging metadata.
- Full runtime reproducibility depends on a compatible external Jasmin assembler. The verified course binary hash is documented but the binary is not committed.
- Native Windows batch scripts are not maintained; Windows users should use WSL or Git Bash.

Additional details are available in [`docs/limitations.md`](docs/limitations.md).

## Author

- [mragetsars](https://github.com/mragetsars)

## License and third-party rights

No open-source license is granted for this repository. Unless a separate written permission applies, the source and documentation may be viewed for educational review but may not be copied, modified, or redistributed.

ANTLR and Jasmin are external tools governed by their respective licenses. Course assignment PDFs, starter archives, judge packages, and course-provided binary dependencies are not included in the tracked repository. See [`docs/NOTICE.md`](docs/NOTICE.md) for details.
