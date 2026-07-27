#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
ANTLR="$ROOT/.tools/antlr-4.13.1-complete.jar"
GRAMMAR="$ROOT/src/main/antlr/SimpleLang.g4"
OUT="$ROOT/build/generated-src/antlr"
[[ -f "$ANTLR" ]] || bash "$ROOT/scripts/setup.sh"
rm -rf "$OUT"
mkdir -p "$OUT"
java -jar "$ANTLR" -Dlanguage=Java -visitor -listener -Xexact-output-dir -o "$OUT" "$GRAMMAR"
echo "Generated parser sources: $OUT"
