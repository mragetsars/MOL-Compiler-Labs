# Validation report

## Validation scope

This report records the final integrated compiler verification performed on July 27, 2026. Generated outputs were removed before validation. The test process rebuilt the ANTLR parser and Java compiler classes from tracked source.

## Environment

| Component | Verified value |
| --- | --- |
| Operating system | Linux x86-64, kernel 6.12.13 |
| Java runtime | OpenJDK 21.0.10 |
| Java compiler | `javac 21.0.10` |
| Python | 3.13.5 |
| Git | 2.47.3 |
| ANTLR | 4.13.1 |
| ANTLR SHA-256 | `bc13a9c57a8dd7d5196888211e5ede657cb64a3ce968608697e4f668251a8487` |
| Jasmin | Course-provided Jasmin 2.4 |
| Jasmin SHA-256 | `090016d6d934c357e406d889a18a04a22d01e6424024c3ce147ede425e192335` |

## Commands

```bash
make clean
make setup
make lint
make verify
```

A separate executable-JAR smoke test was also run:

```bash
make build
java -jar build/mol-compiler.jar --check examples/sample.mol
```

## Verified results

| Check | Result |
| --- | ---: |
| Shell syntax | Passed |
| Python syntax | Passed |
| Whitespace validation | Passed |
| Strict Java compilation | Passed without actionable warnings |
| AST exact-output comparisons | 8 passed |
| Supplied semantic diagnostic comparisons | 12 passed |
| Positive Jasmin generation scenarios | 12 passed |
| Negative diagnostic scenarios | 18 passed |
| Output transactionality and stale-file cleanup | Passed |
| Jasmin assembly scenarios | 12 passed |
| `javap -c -l` inspections | All generated classes passed |
| JVM `-verify` executions | 12 passed |
| Runtime golden-output comparisons | 12 passed |

Final suite marker:

```text
ALL AVAILABLE TESTS PASSED
```

## Coverage notes

The validation corpus exercises syntax, AST visitation, duplicate declarations, undeclared names, visibility, mutability, definite initialization, type compatibility, method arguments, constructor arguments, returns, conditions, reachability, control flow, I/O, structs, object fields, primary inheritance, additional includes, overload resolution, numeric conversions, reference conversions, Jasmin identifier escaping, output transactionality, class assembly, bytecode readability, verifier acceptance, and runtime behavior.

The report does not claim exhaustive language correctness. Remaining scope boundaries are listed in `docs/limitations.md`.
