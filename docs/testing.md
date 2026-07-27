# Testing and verification

## Test entry points

| Command | Purpose | Jasmin required |
| --- | --- | --- |
| `make lint` | Shell and Python syntax, whitespace, generated-parser compatibility, and strict Java compilation. | No |
| `make test` | All deterministic front-end and code-generation checks; JVM tests run when Jasmin is available. | Optional |
| `make verify` | Complete front-end, assembly, bytecode inspection, JVM verification, and runtime comparison. | Yes |
| `make all` | `make lint` followed by full verification. | Yes |

## AST tests

Inputs under `tests/ast/cases/` are parsed and visited by `PrintVisitor`. Output is compared with `tests/ast/expected/` using exact unified diffs.

Success criterion:

```text
AST summary: 8 passed
```

## Semantic tests

The supplied name-analysis and type-analysis programs are stored under `tests/semantic/`. Diagnostics are captured and compared with their expected text after normalizing only the final newline behavior inherited from the original assignment harness.

Success criterion:

```text
Semantic summary: 12 passed
```

## Positive code-generation tests

The Python runner compiles twelve valid scenarios. It validates every Jasmin directory before assembly:

- public class and superclass headers;
- generated default constructors;
- one stack and local limit per method;
- terminated method blocks;
- unique label definitions;
- complete branch-label references;
- required case-specific instruction fragments;
- the static JVM entry-point wrapper for `Main`.

The scenarios cover primitives, conversions, operators, fields, nested member access, structs, control flow, I/O, scope behavior, inheritance, multiple includes, overload specificity, Jasmin-reserved identifiers, and branch initialization.

## Negative tests

Eighteen invalid scenarios must return a nonzero exit code and contain an expected diagnostic fragment. They cover:

- missing returns;
- unknown names;
- non-boolean conditions;
- invalid loop jumps;
- constructor arity;
- private access;
- ambiguous extra includes;
- incompatible assignment;
- syntax errors;
- empty programs;
- duplicate includes;
- incompatible overrides;
- branch-local scope leakage;
- immutable-field reassignment;
- return-type-only overloads;
- non-definite initialization after `if` and `while`.

## Transactionality test

The runner first generates a valid output directory and records every `.j` file byte-for-byte. It then compiles an invalid program into the same destination and confirms the existing output was not modified. Finally, it recompiles a different valid program and confirms that stale `.j` files are removed while unrelated files are preserved.

## JVM integration

When Jasmin is available, each positive scenario is assembled independently. Verification then requires:

1. a `.class` for every `.j` file;
2. successful `javap -c -l` inspection of every class;
3. successful `java -verify` execution of `Main`;
4. runtime output equal to the golden output after line-ending normalization.

`make verify` treats a missing Jasmin assembler as a failure. `make test` reports a skip for only this integration layer and still exercises all earlier checks.

## CI boundary

The GitHub Actions workflow runs `make setup`, `make lint`, and `make test` in a clean Ubuntu environment. Because the course-provided Jasmin binary is not distributed through the repository, CI performs all front-end, generation-structure, diagnostic, and transactionality checks and skips only assembler-dependent runtime checks.

Full verification evidence is produced locally with the documented compatible Jasmin binary and recorded in `docs/reports/validation-report.md`.
