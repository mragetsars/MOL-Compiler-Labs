#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
bash "$ROOT/scripts/build.sh" >/dev/null
CP="$ROOT/build/classes:$ROOT/.tools/antlr-4.13.1-complete.jar"

ast_pass=0
while IFS= read -r -d '' source; do
    name="$(basename "$source" .mol)"
    actual="$ROOT/build/tests/ast/$name.txt"
    expected="$ROOT/tests/ast/expected/$name.txt"
    mkdir -p "$(dirname "$actual")"
    java -cp "$CP" mol.cli.MolCompiler --print-ast "$source" > "$actual"
    diff -u "$expected" "$actual"
    echo "PASS ast: $name"
    ast_pass=$((ast_pass + 1))
done < <(find "$ROOT/tests/ast/cases" -name '*.mol' -print0 | sort -z)

echo "AST summary: $ast_pass passed"
semantic_pass=0
while IFS= read -r -d '' source; do
    relative="${source#"$ROOT/tests/semantic/"}"
    group="${relative%%/*}"
    name="$(basename "$source" .mol)"
    expected="$ROOT/tests/semantic/$group/expected/$name.txt"
    actual_file="$ROOT/build/tests/semantic/$group/$name.txt"
    mkdir -p "$(dirname "$actual_file")"
    java -cp "$CP" mol.cli.MolCompiler --check "$source" > "$actual_file" 2>&1 || true
    expected_text="$(cat "$expected")"
    actual_text="$(cat "$actual_file")"
    if [[ "$actual_text" != "$expected_text" ]]; then
        printf 'FAIL semantic: %s\nExpected:\n%s\nActual:\n%s\n' "$relative" "$expected_text" "$actual_text" >&2
        exit 1
    fi
    echo "PASS semantic: $relative"
    semantic_pass=$((semantic_pass + 1))
done < <(find "$ROOT/tests/semantic" -path '*/cases/*.mol' -print0 | sort -z)

echo "Semantic summary: $semantic_pass passed"
