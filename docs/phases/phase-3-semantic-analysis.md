# Phase 3: semantic analysis

## Scope

The third phase adds name analysis, type analysis, visibility checks, mutability checks, definite-initialization diagnostics, method-call validation, and bonus reachability warnings.

## Input and output

- Input: a parsed MOL AST.
- Output: ordered source-line diagnostics.

## Historical tag

```text
phase-3-semantic-analysis
```

## Verification

Seven supplied name-analysis cases and five supplied type-analysis cases matched their expected output.

## Historical limitations

The supplied tests did not expose several control-flow and field-mutability edge cases. Those issues are corrected after phase four and retained under `tests/regression/` on the integrated branch.
