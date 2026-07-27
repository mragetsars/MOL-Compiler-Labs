# Phase 4: Jasmin and JVM code generation

## Scope

The fourth phase indexes declarations and emits Jasmin classes for MOL modules and structs. It covers fields, constructors, methods, local slots, primitive and reference operations, control flow, I/O, module inclusion, overloads, and the JVM entry point.

## Input and output

- Input: a parsed MOL AST.
- Output: transactional Jasmin `.j` files, optionally assembled into JVM `.class` files.

## Historical tag

```text
phase-4-code-generation
```

## Verification

The historical phase-four suite passed eleven valid programs, fourteen invalid programs, output transactionality, Jasmin assembly, class inspection, JVM verification, and runtime comparisons.

## Historical limitations

At this milestone, the command-line entry point invoked the code generator directly. The subsequent integrated compiler makes phase-three semantic analysis a mandatory gate and adds permanent edge-case regressions.
