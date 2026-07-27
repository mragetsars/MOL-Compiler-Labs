# Phase 1: lexer and parser

## Scope

The first phase defines the MOL lexical tokens and grammar and provides a command-line syntax-validation path.

## Input and output

- Input: a UTF-8 `.mol` source file.
- Output: successful parse status or syntax diagnostics.

## Historical tag

```text
phase-1-parser
```

## Verification

Five supplied parser inputs were accepted by the phase grammar.

## Historical limitations

The original phase-one Java scaffold did not provide the complete AST required by later assignments. The cumulative history replaces that scaffold in phase two while retaining this tag as the parser milestone.
