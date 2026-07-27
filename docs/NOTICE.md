# Third-party notices

## ANTLR 4.13.1

The build uses the ANTLR 4.13.1 complete JAR to generate the MOL lexer and parser and to provide the Java runtime classes required by the compiler.

- Project: ANTLR
- Version: 4.13.1
- Source used by setup: `https://www.antlr.org/download/antlr-4.13.1-complete.jar`
- Expected SHA-256: `bc13a9c57a8dd7d5196888211e5ede657cb64a3ce968608697e4f668251a8487`
- Storage: downloaded to ignored path `.tools/antlr-4.13.1-complete.jar`
- Redistribution in this repository: no binary is tracked

ANTLR remains subject to its own copyright and license terms.

## Jasmin assembler

Full verification uses an external Jasmin assembler to translate generated `.j` files into JVM `.class` files.

The validated environment used the course-provided Jasmin 2.4 binary with this SHA-256 value:

```text
090016d6d934c357e406d889a18a04a22d01e6424024c3ce147ede425e192335
```

- Expected local path: `.tools/jasmin.jar`
- Alternative path mechanism: `JASMIN_SOURCE` during setup or `JASMIN_JAR` during assembly/testing
- Redistribution in this repository: no binary is tracked
- Rights status: the course-provided binary's redistribution permission was not established

Users are responsible for obtaining and using Jasmin under the terms applicable to their selected distribution.

## Course materials

The original assignment PDFs, starter archives, judge packages, reference ZIP files, and supplied binary dependencies are not included in the tracked repository. Their copyrights and redistribution conditions remain with their respective authors and providers.

The repository contains the author's implementation, derived test organization, and documentation only to the extent represented by tracked files.
