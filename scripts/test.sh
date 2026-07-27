#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
"$ROOT/scripts/build.sh" >/dev/null
CP="$ROOT/build/classes:$ROOT/.tools/antlr-4.13.1-complete.jar"
ast_pass=0
while IFS= read -r -d '' source; do
    name="$(basename "$source" .mol)"
    actual="$ROOT/build/tests/ast/$name.txt"
    expected="$ROOT/tests/ast/expected/$name.txt"
    mkdir -p "$(dirname "$actual")"
    java -cp "$CP" SimpleLang --print-ast "$source" > "$actual"
    diff -u "$expected" "$actual"
    echo "PASS ast: $name"
    ast_pass=$((ast_pass + 1))
done < <(find "$ROOT/tests/ast/cases" -name '*.mol' -print0 | sort -z)
echo "AST summary: $ast_pass passed"
