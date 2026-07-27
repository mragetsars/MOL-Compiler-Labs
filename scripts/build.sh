#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
ANTLR="$ROOT/.tools/antlr-4.13.1-complete.jar"
CLASSES="$ROOT/build/classes"
JAR="$ROOT/build/mol-compiler.jar"
"$ROOT/scripts/generate_parser.sh" >/dev/null
rm -rf "$CLASSES"
mkdir -p "$CLASSES"
mapfile -d '' SOURCES < <(find "$ROOT/src/main/java" "$ROOT/build/generated-src/antlr" -name '*.java' -print0 | sort -z)
LINT=(-Xlint:all)
MAJOR="$(javac -version 2>&1 | awk '{print $2}' | cut -d. -f1)"
if [[ "$MAJOR" =~ ^[0-9]+$ ]] && (( MAJOR >= 21 )); then LINT+=(-Xlint:-this-escape); fi
javac -encoding UTF-8 "${LINT[@]}" -cp "$ANTLR" -d "$CLASSES" "${SOURCES[@]}"
jar --create --file "$JAR" --main-class mol.cli.MolCompiler -C "$CLASSES" .
echo "Compiler jar: $JAR"
