# Limitations

## Language specification

The implemented grammar follows the supplied assignment materials and test corpus. The repository does not define a separately versioned formal specification, conformance suite, or compatibility policy for third-party MOL implementations.

## Error recovery

ANTLR collects syntax errors, but the compiler stops before semantic analysis when any syntax error is present. It does not attempt semantic recovery from malformed AST regions or produce IDE-style cascading diagnostics.

## Include model

MOL permits module inclusion, while the JVM permits only one class superclass. The compiler uses the first include as the JVM superclass and lowers additional includes to composition with generated delegate fields and bridge methods.

Consequences:

- ambiguous methods from additional includes must be resolved explicitly in the including module;
- fields of secondary includes are not flattened into the including class;
- cyclic include graphs are rejected;
- behavior is designed for the assignment corpus rather than general multiple-inheritance semantics.

## Semantic analysis

The analyzer supports definite initialization, access control, mutability, numeric widening, primary-reference widening, method resolution, constructor validation, and reachability diagnostics. It is not a general data-flow framework and does not model exceptions, concurrency, alias-sensitive heap updates, reflection, or interprocedural fixed points beyond its method field-effect summaries.

## Code generation

- `.limit stack` and `.limit locals` are fixed to `128` as required by the assignment instead of being minimized from control-flow analysis.
- The compiler emits Jasmin directly and has no intermediate representation optimized for transformations.
- No dead-code elimination, constant folding, common-subexpression elimination, register allocation, or bytecode-size optimization is performed.
- Source-level debugging metadata is limited.
- The output contract assumes an executable `Main` module with a compatible `main` method.

## Tooling and platforms

- JDK 17 or newer is required.
- The maintained automation is POSIX-shell based. Windows users should use WSL or Git Bash.
- ANTLR is downloaded and checksum-verified by `make setup`.
- Full verification requires a compatible external Jasmin assembler. The verified course-provided binary is not tracked because redistribution rights were not established.

## Project status

The repository is complete for its documented educational scope and verified corpus. It should not be interpreted as a production-ready compiler, secure sandbox, stable public language implementation, or drop-in replacement for a general JVM language toolchain.
