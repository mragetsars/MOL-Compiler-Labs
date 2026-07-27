#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
"$ROOT/scripts/build.sh" >/dev/null
CP="$ROOT/build/classes:$ROOT/.tools/antlr-4.13.1-complete.jar"
pass=0
while IFS= read -r -d '' source; do
    java -cp "$CP" SimpleLang --parse-only "$source"
    echo "PASS parser: ${source#$ROOT/}"
    pass=$((pass + 1))
done < <(find "$ROOT/tests/parser/cases" -name '*.mol' -print0 | sort -z)
echo "Parser summary: $pass passed"
