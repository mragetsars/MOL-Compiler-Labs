#!/usr/bin/env python3
"""Regression suite for the MOL compiler code generator.

The suite always compiles the Java compiler, generates Jasmin for positive
programs, checks structural invariants, and verifies diagnostic failures. If a
Jasmin assembler is available, it additionally assembles every class, runs the
JVM verifier, and compares program output with golden files.
"""

from __future__ import annotations

import argparse
import os
import re
import shutil
import subprocess
import sys
from dataclasses import dataclass
from pathlib import Path
from typing import Iterable, Sequence

ROOT = Path(__file__).resolve().parents[2]
BUILD_CLASSES = ROOT / "build" / "classes"
GENERATED_ROOT = ROOT / "build" / "tests" / "generated"
ANTLR_JAR = ROOT / ".tools" / "antlr-4.13.1-complete.jar"
DEFAULT_JASMIN_JAR = ROOT / ".tools" / "jasmin.jar"


class TestFailure(RuntimeError):
    """Raised when a compiler regression is detected."""


@dataclass(frozen=True)
class PositiveCase:
    name: str
    source: Path
    expected_output: Path
    stdin: str = ""


@dataclass(frozen=True)
class NegativeCase:
    name: str
    source: Path
    diagnostic_fragment: str


POSITIVE_CASES = (
    PositiveCase("sample", ROOT / "examples" / "sample.mol", ROOT / "tests" / "codegen" / "expected" / "sample.txt"),
    PositiveCase("control_flow", ROOT / "tests" / "codegen" / "cases" / "control_flow.mol", ROOT / "tests" / "codegen" / "expected" / "control_flow.txt"),
    PositiveCase("structs", ROOT / "tests" / "codegen" / "cases" / "structs.mol", ROOT / "tests" / "codegen" / "expected" / "structs.txt"),
    PositiveCase("primitives", ROOT / "tests" / "codegen" / "cases" / "primitives.mol", ROOT / "tests" / "codegen" / "expected" / "primitives.txt"),
    PositiveCase("multiple_includes", ROOT / "tests" / "codegen" / "cases" / "multiple_includes.mol", ROOT / "tests" / "codegen" / "expected" / "multiple_includes.txt"),
    PositiveCase("inheritance_and_references", ROOT / "tests" / "codegen" / "cases" / "inheritance_and_references.mol", ROOT / "tests" / "codegen" / "expected" / "inheritance_and_references.txt"),
    PositiveCase("operators_and_members", ROOT / "tests" / "codegen" / "cases" / "operators_and_members.mol", ROOT / "tests" / "codegen" / "expected" / "operators_and_members.txt"),
    PositiveCase("scopes_and_early_return", ROOT / "tests" / "codegen" / "cases" / "scopes_and_early_return.mol", ROOT / "tests" / "codegen" / "expected" / "scopes_and_early_return.txt"),
    PositiveCase("input", ROOT / "tests" / "codegen" / "cases" / "input.mol", ROOT / "tests" / "codegen" / "expected" / "input.txt", "42 true Z 1.5 2.25\n"),
    PositiveCase("reference_overload_specificity", ROOT / "tests" / "codegen" / "cases" / "reference_overload_specificity.mol", ROOT / "tests" / "codegen" / "expected" / "reference_overload_specificity.txt"),
    PositiveCase("jasmin_reserved_identifiers", ROOT / "tests" / "codegen" / "cases" / "jasmin_reserved_identifiers.mol", ROOT / "tests" / "codegen" / "expected" / "jasmin_reserved_identifiers.txt"),
    PositiveCase("initialized_after_if_else", ROOT / "tests" / "regression" / "valid" / "initialized_after_if_else.mol", ROOT / "tests" / "regression" / "expected" / "initialized_after_if_else.txt"),
)

NEGATIVE_CASES = (
    NegativeCase("missing_return", ROOT / "tests" / "codegen" / "invalid" / "missing_return.mol", "may finish without returning"),
    NegativeCase("unknown_variable", ROOT / "tests" / "codegen" / "invalid" / "unknown_variable.mol", "missing not declared"),
    NegativeCase("non_boolean_condition", ROOT / "tests" / "codegen" / "invalid" / "non_boolean_condition.mol", "Condition type must be bool"),
    NegativeCase("break_outside_loop", ROOT / "tests" / "codegen" / "invalid" / "break_outside_loop.mol", "break may only be used inside a loop"),
    NegativeCase("constructor_arity", ROOT / "tests" / "codegen" / "invalid" / "constructor_arity.mol", "Constructor argument count mismatch"),
    NegativeCase("private_method_access", ROOT / "tests" / "codegen" / "invalid" / "private_method_access.mol", "hidden is private"),
    NegativeCase("ambiguous_extra_include", ROOT / "tests" / "codegen" / "invalid" / "ambiguous_extra_include.mol", "Ambiguous method"),
    NegativeCase("incompatible_assignment", ROOT / "tests" / "codegen" / "invalid" / "incompatible_assignment.mol", "Type mismatch in assignment"),
    NegativeCase("syntax_error", ROOT / "tests" / "codegen" / "invalid" / "syntax_error.mol", "Compilation failed due to syntax errors"),
    NegativeCase("empty_program", ROOT / "tests" / "codegen" / "invalid" / "empty_program.mol", "Program contains no module or struct declarations"),
    NegativeCase("duplicate_include", ROOT / "tests" / "codegen" / "invalid" / "duplicate_include.mol", "Duplicate module name in includes list"),
    NegativeCase("reduced_override_visibility", ROOT / "tests" / "codegen" / "invalid" / "reduced_override_visibility.mol", "cannot reduce the visibility"),
    NegativeCase("incompatible_override_return", ROOT / "tests" / "codegen" / "invalid" / "incompatible_override_return.mol", "must keep inherited return type"),
    NegativeCase("branch_local_scope", ROOT / "tests" / "codegen" / "invalid" / "branch_local_scope.mol", "Unknown field 'hidden'"),
    NegativeCase("immutable_field_reassignment", ROOT / "tests" / "regression" / "invalid" / "immutable_field_reassignment.mol", "Cannot modify immutable field value"),
    NegativeCase("return_type_only_overload", ROOT / "tests" / "regression" / "invalid" / "return_type_only_overload.mol", "value already defined"),
    NegativeCase("uninitialized_after_if", ROOT / "tests" / "regression" / "invalid" / "uninitialized_after_if.mol", "x is uninitialized"),
    NegativeCase("uninitialized_after_while", ROOT / "tests" / "regression" / "invalid" / "uninitialized_after_while.mol", "x is uninitialized"),
)

BRANCH_PATTERN = re.compile(
    r"^(?:goto|if(?:eq|ne|lt|le|gt|ge|null|nonnull)|"
    r"if_[ai]cmp(?:eq|ne|lt|le|gt|ge))\s+([A-Za-z_$][\w$]*)$"
)
LABEL_PATTERN = re.compile(r"^([A-Za-z_$][\w$]*):$")


def run(
    command: Sequence[str],
    *,
    cwd: Path = ROOT,
    input_text: str | None = None,
    check: bool = True,
) -> subprocess.CompletedProcess[str]:
    """Run a subprocess with deterministic UTF-8 text handling."""
    completed = subprocess.run(
        list(command),
        cwd=cwd,
        input=input_text,
        text=True,
        encoding="utf-8",
        errors="replace",
        stdout=subprocess.PIPE,
        stderr=subprocess.PIPE,
        check=False,
    )
    if check and completed.returncode != 0:
        rendered = " ".join(command)
        raise TestFailure(
            f"Command failed ({completed.returncode}): {rendered}\n"
            f"stdout:\n{completed.stdout}\nstderr:\n{completed.stderr}"
        )
    return completed


def build_compiler() -> None:
    if os.name == "nt":
        run(["cmd", "/c", str(ROOT / "scripts" / "build.bat")])
    else:
        run(["bash", str(ROOT / "scripts" / "build.sh")])
    if not (BUILD_CLASSES / "mol" / "cli" / "MolCompiler.class").is_file():
        raise TestFailure("Build did not produce mol/cli/MolCompiler.class")


def compiler_command(source: Path, output: Path) -> list[str]:
    classpath = os.pathsep.join((str(BUILD_CLASSES), str(ANTLR_JAR)))
    return ["java", "-cp", classpath, "mol.cli.MolCompiler", str(source), str(output)]


def compile_positive_cases() -> dict[str, Path]:
    shutil.rmtree(GENERATED_ROOT, ignore_errors=True)
    GENERATED_ROOT.mkdir(parents=True, exist_ok=True)
    outputs: dict[str, Path] = {}
    for case in POSITIVE_CASES:
        output = GENERATED_ROOT / case.name
        completed = run(compiler_command(case.source, output))
        if "Generated Jasmin files:" not in completed.stdout:
            raise TestFailure(f"{case.name}: compiler did not report generated files")
        jasmin_files = sorted(output.glob("*.j"))
        if not jasmin_files:
            raise TestFailure(f"{case.name}: no Jasmin files were generated")
        validate_jasmin_directory(case.name, output)
        outputs[case.name] = output
        print(f"PASS generate: {case.name} ({len(jasmin_files)} class(es))")
    return outputs


def split_methods(lines: Sequence[str]) -> Iterable[tuple[str, list[str]]]:
    current_name: str | None = None
    current: list[str] = []
    for raw_line in lines:
        line = raw_line.strip()
        if line.startswith(".method "):
            if current_name is not None:
                raise TestFailure(f"nested method declaration near: {line}")
            current_name = line
            current = [line]
        elif current_name is not None:
            current.append(line)
            if line == ".end method":
                yield current_name, current
                current_name = None
                current = []
    if current_name is not None:
        raise TestFailure(f"unterminated method: {current_name}")


def validate_jasmin_directory(case_name: str, directory: Path) -> None:
    for path in sorted(directory.glob("*.j")):
        text = path.read_text(encoding="utf-8")
        lines = text.splitlines()
        if not lines or not lines[0].startswith(".class public "):
            raise TestFailure(f"{case_name}/{path.name}: missing public class header")
        if len(lines) < 2 or not lines[1].startswith(".super "):
            raise TestFailure(f"{case_name}/{path.name}: missing superclass header")
        if "TODO" in text.upper() or "null" in text.split("\n", 1)[0]:
            raise TestFailure(f"{case_name}/{path.name}: placeholder text leaked into output")

        methods = list(split_methods(lines))
        if not methods:
            raise TestFailure(f"{case_name}/{path.name}: class has no methods")
        if not any(" <init>()V" in name for name, _ in methods):
            raise TestFailure(f"{case_name}/{path.name}: default constructor was not generated")

        for method_name, method_lines in methods:
            if method_lines.count(".limit stack 128") != 1:
                raise TestFailure(f"{case_name}/{path.name}: bad stack limit in {method_name}")
            if method_lines.count(".limit locals 128") != 1:
                raise TestFailure(f"{case_name}/{path.name}: bad locals limit in {method_name}")
            validate_method_labels(case_name, path.name, method_name, method_lines)

    main_file = directory / "Main.j"
    if main_file.exists():
        main_text = main_file.read_text(encoding="utf-8")
        if ".method public static main([Ljava/lang/String;)V" not in main_text:
            raise TestFailure(f"{case_name}: Main.j has no JVM entry-point wrapper")

    validate_case_specific_fragments(case_name, directory)


def validate_method_labels(
    case_name: str,
    file_name: str,
    method_name: str,
    lines: Sequence[str],
) -> None:
    definitions: set[str] = set()
    references: set[str] = set()
    for line in lines:
        label_match = LABEL_PATTERN.fullmatch(line)
        if label_match:
            label = label_match.group(1)
            if label in definitions:
                raise TestFailure(
                    f"{case_name}/{file_name}: duplicate label {label} in {method_name}"
                )
            definitions.add(label)
            continue
        branch_match = BRANCH_PATTERN.fullmatch(line)
        if branch_match:
            references.add(branch_match.group(1))
    missing = sorted(references - definitions)
    if missing:
        raise TestFailure(
            f"{case_name}/{file_name}: undefined labels {missing} in {method_name}"
        )


def require_fragments(path: Path, fragments: Sequence[str]) -> None:
    text = path.read_text(encoding="utf-8")
    missing = [fragment for fragment in fragments if fragment not in text]
    if missing:
        raise TestFailure(f"{path}: missing expected fragments: {missing}")


def validate_case_specific_fragments(case_name: str, directory: Path) -> None:
    if case_name == "sample":
        require_fragments(directory / "BaseModule.j", ("iadd", "ireturn"))
        require_fragments(
            directory / "Main.j",
            ("imul", "invokevirtual Main/process(I)I", "invokevirtual BaseModule/process(I)I"),
        )
    elif case_name == "control_flow":
        require_fragments(
            directory / "Main.j",
            ("for_condition_", "for_update_", "while_condition_", "while_end_"),
        )
    elif case_name == "structs":
        require_fragments(
            directory / "Point.j",
            (".field public x I", ".field public y I", ".method public <init>(II)V"),
        )
        require_fragments(directory / "Main.j", ("putfield Point/x I", "invokevirtual Point/sum()I"))
    elif case_name == "primitives":
        require_fragments(directory / "Main.j", ("i2d", "f2d", "ddiv", "dcmp"))
    elif case_name == "multiple_includes":
        require_fragments(
            directory / "Main.j",
            (
                ".super First",
                ".field private $include$Second LSecond;",
                "getfield Main/$include$Second LSecond;",
                "invokevirtual Second/second()I",
            ),
        )
    elif case_name == "inheritance_and_references":
        require_fragments(directory / "Child.j", (".super Parent", ".method public value()I"))
        require_fragments(
            directory / "Main.j",
            ("invokevirtual Parent/value()I", "if_acmpeq"),
        )
    elif case_name == "operators_and_members":
        require_fragments(
            directory / "Main.j",
            (
                "putfield Inner/value I",
                "getfield Outer/\\u0069nner LInner;",
                "invokespecial Main/choose(I)I",
                "invokevirtual Main/choose(D)I",
                "isub",
                "ineg",
            ),
        )
    elif case_name == "scopes_and_early_return":
        require_fragments(
            directory / "Main.j",
            ("ireturn", "ldc 999", "ldc 888", "invokevirtual Main/choose(I)I"),
        )
    elif case_name == "input":
        require_fragments(
            directory / "Main.j",
            (
                ".field private static $scanner Ljava/util/Scanner;",
                ".method static <clinit>()V",
                "java/util/Scanner/nextInt()I",
                "java/util/Scanner/nextBoolean()Z",
                "java/util/Scanner/nextFloat()F",
                "java/util/Scanner/nextDouble()D",
                "java/lang/String/charAt(I)C",
            ),
        )
    elif case_name == "reference_overload_specificity":
        require_fragments(
            directory / "Main.j",
            ("invokevirtual Main/pick(LB;)I",),
        )
    elif case_name == "jasmin_reserved_identifiers":
        require_fragments(
            directory / "inner.j",
            (
                ".class public \\u0069nner",
                ".field public \\u0069add I",
                ".method public \\u006dethod()I",
                "getfield \\u0069nner/\\u0069add I",
            ),
        )


def run_negative_cases() -> None:
    invalid_root = ROOT / "build" / "tests" / "invalid"
    shutil.rmtree(invalid_root, ignore_errors=True)
    invalid_root.mkdir(parents=True, exist_ok=True)
    for case in NEGATIVE_CASES:
        completed = run(
            compiler_command(case.source, invalid_root / case.name),
            check=False,
        )
        combined = completed.stdout + completed.stderr
        if completed.returncode == 0:
            raise TestFailure(f"{case.name}: invalid program compiled successfully")
        if case.diagnostic_fragment not in combined:
            raise TestFailure(
                f"{case.name}: expected diagnostic fragment {case.diagnostic_fragment!r}\n"
                f"actual output:\n{combined}"
            )
        print(f"PASS diagnostic: {case.name}")


def test_output_transactionality() -> None:
    directory = ROOT / "build" / "tests" / "transactional"
    shutil.rmtree(directory, ignore_errors=True)
    directory.mkdir(parents=True)

    run(compiler_command(ROOT / "examples" / "sample.mol", directory))
    before = {path.name: path.read_bytes() for path in directory.glob("*.j")}
    if set(before) != {"BaseModule.j", "Main.j"}:
        raise TestFailure(f"transactional setup produced unexpected files: {sorted(before)}")

    failed = run(
        compiler_command(ROOT / "tests" / "codegen" / "invalid" / "missing_return.mol", directory),
        check=False,
    )
    if failed.returncode == 0:
        raise TestFailure("transactional test: invalid compilation unexpectedly succeeded")
    after_failure = {path.name: path.read_bytes() for path in directory.glob("*.j")}
    if after_failure != before:
        raise TestFailure("failed compilation modified previously generated Jasmin files")

    sentinel = directory / "keep.txt"
    stale = directory / "Stale.j"
    sentinel.write_text("preserve me\n", encoding="utf-8")
    stale.write_text("stale\n", encoding="utf-8")
    run(compiler_command(ROOT / "tests" / "codegen" / "cases" / "control_flow.mol", directory))
    if sorted(path.name for path in directory.glob("*.j")) != ["Main.j"]:
        raise TestFailure("successful recompilation did not remove stale .j files")
    if sentinel.read_text(encoding="utf-8") != "preserve me\n":
        raise TestFailure("compiler removed or modified an unrelated output file")
    print("PASS output transactionality and cleanup")


def locate_jasmin(explicit: str | None) -> Path | None:
    candidates = []
    if explicit:
        candidates.append(Path(explicit))
    if os.environ.get("JASMIN_JAR"):
        candidates.append(Path(os.environ["JASMIN_JAR"]))
    candidates.append(DEFAULT_JASMIN_JAR)
    for candidate in candidates:
        resolved = candidate.expanduser().resolve()
        if resolved.is_file():
            return resolved
    return None


def integration_test(jasmin_jar: Path, outputs: dict[str, Path]) -> None:
    print(f"Using Jasmin assembler: {jasmin_jar}")
    for case in POSITIVE_CASES:
        directory = outputs[case.name]
        for class_file in directory.glob("*.class"):
            class_file.unlink()
        jasmin_files = sorted(path.name for path in directory.glob("*.j"))
        assembled = run(
            ["java", "-jar", str(jasmin_jar), *jasmin_files],
            cwd=directory,
            check=False,
        )
        assembler_output = assembled.stdout + assembled.stderr
        if assembled.returncode != 0 or re.search(
            r"(?im)(?:^|\b)(?:JAS Error|Error -|Found \d+ errors?)",
            assembler_output,
        ):
            raise TestFailure(
                f"{case.name}: Jasmin reported an assembly error\n{assembler_output}"
            )
        expected_classes = {Path(name).with_suffix(".class").name for name in jasmin_files}
        class_files = sorted(directory.glob("*.class"))
        actual_classes = {path.name for path in class_files}
        missing_classes = sorted(expected_classes - actual_classes)
        if missing_classes:
            raise TestFailure(
                f"{case.name}: Jasmin did not create class files {missing_classes}\n"
                f"assembler output:\n{assembler_output}"
            )

        # javap catches malformed descriptors and gives an independent class-file read.
        for class_file in class_files:
            run(["javap", "-c", "-l", class_file.name], cwd=directory)

        completed = run(
            ["java", "-verify", "-cp", str(directory), "Main"],
            cwd=directory,
            input_text=case.stdin,
        )
        expected = normalize_output(case.expected_output.read_text(encoding="utf-8"))
        actual = normalize_output(completed.stdout)
        if actual != expected:
            raise TestFailure(
                f"{case.name}: runtime output mismatch\n"
                f"expected:\n{expected}\nactual:\n{actual}\nstderr:\n{completed.stderr}"
            )
        print(f"PASS runtime: {case.name}")


def normalize_output(text: str) -> str:
    return "\n".join(line.rstrip() for line in text.replace("\r\n", "\n").strip().split("\n")) + "\n"


def parse_args() -> argparse.Namespace:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--jasmin", help="path to jasmin.jar")
    parser.add_argument(
        "--require-jasmin",
        action="store_true",
        help="fail instead of skipping JVM integration tests when jasmin.jar is absent",
    )
    return parser.parse_args()


def main() -> int:
    args = parse_args()
    try:
        build_compiler()
        print("PASS build: strict javac lint")
        outputs = compile_positive_cases()
        run_negative_cases()
        test_output_transactionality()
        jasmin_jar = locate_jasmin(args.jasmin)
        if jasmin_jar is None:
            message = (
                "SKIP runtime: .tools/jasmin.jar is not present; "
                "generation, structure, and diagnostics were fully tested"
            )
            if args.require_jasmin:
                raise TestFailure(message)
            print(message)
        else:
            integration_test(jasmin_jar, outputs)
        print("ALL AVAILABLE TESTS PASSED")
        return 0
    except (OSError, TestFailure) as exception:
        print(f"TEST FAILURE: {exception}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    raise SystemExit(main())
