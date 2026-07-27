# Phase history

The repository history is cumulative. Each annotated tag records a working assignment milestone, while `main` continues with integration, defect correction, package cleanup, documentation, and CI.

## Milestones

| Tag | Historical purpose | Verification at the tag |
| --- | --- | --- |
| `phase-1-parser` | Introduce the MOL grammar and command-line syntax validation. | Five supplied parser inputs accepted by the grammar. |
| `phase-2-ast` | Add the complete typed AST and visitor-based summary output. | Eight outputs matched expected files byte-for-byte. |
| `phase-3-semantic-analysis` | Add declaration, access, type, initialization, and reachability diagnostics. | Seven name-analysis and five type-analysis fixtures matched exactly. |
| `phase-4-code-generation` | Add Jasmin emission, assembly helpers, JVM entry point, and the original phase-four regression suite. | Eleven valid programs, fourteen invalid programs, assembly, `javap`, `java -verify`, and runtime comparisons passed. |
| `integrated-compiler` | Make semantic analysis a mandatory code-generation gate and retain corrected edge conditions as regressions. | The complete repository verification described in `docs/reports/validation-report.md` passed. |

## Post-phase-four integration

The original assignments were not a direct runtime pipeline: each phase contained a progressively expanded snapshot, and the phase-four entry point invoked code generation without the phase-three analyzer. The integrated branch resolves that boundary by using one grammar, one AST, one semantic stage, and one code-generation stage.

The integration work also corrected the following defects that were not covered by the supplied semantic tests:

- initialization assigned only inside an `if` branch incorrectly leaked after the branch;
- initialization assigned only inside a loop incorrectly leaked after the loop;
- reassignment of immutable object fields was not rejected;
- methods that differed only by return type were incorrectly considered distinct overloads;
- numeric and reference widening rules did not match valid code-generation programs;
- constructor expressions and inherited-reference overload specificity required consistent semantic handling.

Each corrected behavior has either an explicit regression fixture or coverage in the integrated positive scenarios.

## Inspecting milestones

List tags:

```bash
git tag -n
```

Inspect a tag without moving the current branch:

```bash
git show phase-4-code-generation:README.md
```

Create a temporary worktree for a historical phase:

```bash
git worktree add ../mol-phase-2 phase-2-ast
```

Remove it when finished:

```bash
git worktree remove ../mol-phase-2
```
