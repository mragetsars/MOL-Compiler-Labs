# Phase 2: abstract syntax tree

## Scope

The second phase adds typed AST nodes for top-level declarations, members, statements, expressions, locations, literals, operators, and types. It also adds the visitor hierarchy and the assignment-defined summary printer.

## Input and output

- Input: a syntactically valid MOL source file.
- Output: a typed AST and a deterministic summary produced by `PrintVisitor`.

## Historical tag

```text
phase-2-ast
```

## Verification

Eight supplied AST cases matched their expected outputs byte-for-byte.

## Historical limitations

This phase constructs and inspects syntax but does not resolve declarations or enforce semantic correctness.
