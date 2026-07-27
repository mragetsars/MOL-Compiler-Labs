# MOL Compiler Labs

> **Programming Languages and Compilers — Four-phase university compiler project**

## Overview

This repository begins with the lexical and syntax-analysis phase of a compiler for the MOL educational language. The first phase defines the grammar with ANTLR and validates the supplied source programs without syntax errors.

## Objectives

- Define the MOL lexical and syntactic grammar.
- Generate a Java lexer and parser with ANTLR 4.13.1.
- Provide a reproducible parser build and smoke-test workflow.

## Repository structure

```text
MOL-Compiler-Labs/
├── src/main/antlr/       # Authoritative MOL grammar
├── src/main/java/        # Parser command-line entry point
├── tests/parser/cases/   # Valid syntax fixtures from phase one
├── scripts/              # Setup, parser generation, build, test, and cleanup
├── Makefile              # Stable task-runner interface
└── README.md             # Project overview and commands
```

## Getting started

```bash
make setup
make build
make test
make run FILE=tests/parser/cases/sample1.mol
```

JDK 17 or newer, Python 3, Bash, and either `curl` or `wget` are required.

## Verification and testing

`make test` regenerates the ANTLR sources, compiles the parser with Java lint checks, and parses every phase-one fixture. A successful run reports five passing parser cases.

## Status

In Progress

## Author

[mragetsars](https://github.com/mragetsars)

## License and data rights

No open-source license is granted for the first-party source code at this stage. Course specifications and third-party binary tools are not tracked in Git.
