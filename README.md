# MOL Compiler Labs

> **Programming Languages and Compilers — Four-phase university compiler project**

## Overview

The second project phase extends the ANTLR front end with a typed abstract syntax tree and a visitor infrastructure. MOL source files are parsed directly into AST nodes, and `PrintVisitor` produces a deterministic structural summary used by the supplied regression fixtures.

## Objectives

- Preserve syntax validation from phase one.
- Construct modules, structs, fields, methods, statements, expressions, and types as AST nodes.
- Traverse the AST through a reusable visitor interface.
- Compare printed AST summaries with eight reference outputs.

## Architecture

```text
MOL source → ANTLR lexer/parser → AST nodes → PrintVisitor → structural summary
```

## Repository structure

```text
MOL-Compiler-Labs/
├── src/main/antlr/          # Grammar with embedded AST construction actions
├── src/main/java/main/ast/  # Typed AST hierarchy
├── src/main/java/main/visitor/ # Visitor interfaces and AST printer
├── tests/parser/cases/      # Phase-one syntax fixtures
├── tests/ast/               # AST fixtures and reference summaries
├── scripts/                 # Reproducible build and test commands
├── Makefile                 # User-facing task interface
└── README.md                # Project overview and commands
```

## Getting started

```bash
make setup
make build
make test
make ast FILE=tests/ast/cases/sample1.mol
```

JDK 17 or newer, Python 3, Bash, and either `curl` or `wget` are required.

## Verification and testing

`make test` validates all phase-one parser fixtures and compares the eight AST summaries byte-for-byte with their expected outputs.

## Status

In Progress

## Author

[mragetsars](https://github.com/mragetsars)

## License and data rights

No open-source license is granted for the first-party source code at this stage. Course specifications and third-party binary tools are not tracked in Git.
