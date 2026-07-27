#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
ANTLR="$ROOT/.tools/antlr-4.13.1-complete.jar"
CLASSES="$ROOT/build/classes"
COMPILER_JAR="$ROOT/build/mol-compiler.jar"
MANIFEST="$ROOT/build/manifest.mf"

command -v java >/dev/null 2>&1 || { echo "error: java was not found" >&2; exit 2; }
command -v javac >/dev/null 2>&1 || { echo "error: javac was not found" >&2; exit 2; }
command -v jar >/dev/null 2>&1 || { echo "error: jar was not found" >&2; exit 2; }
[[ -f "$ANTLR" ]] || bash "$ROOT/scripts/setup.sh"

JAVAC_VERSION="$(javac -version 2>&1 | awk '{print $2}')"
JAVAC_MAJOR="${JAVAC_VERSION%%.*}"
if [[ "$JAVAC_MAJOR" == "1" ]]; then
    JAVAC_MAJOR="$(printf '%s' "$JAVAC_VERSION" | cut -d. -f2)"
fi
if [[ ! "$JAVAC_MAJOR" =~ ^[0-9]+$ ]] || (( JAVAC_MAJOR < 17 )); then
    echo "error: JDK 17 or newer is required; found javac $JAVAC_VERSION" >&2
    exit 2
fi

bash "$ROOT/scripts/generate_parser.sh" >/dev/null
rm -rf "$CLASSES"
mkdir -p "$CLASSES"
mapfile -d '' SOURCES < <(
    find "$ROOT/src/main/java" "$ROOT/build/generated-src/antlr" \
        -type f -name '*.java' -print0 | sort -z
)
(( ${#SOURCES[@]} > 0 )) || { echo "error: no Java source files were found" >&2; exit 2; }

LINT=(-Xlint:all)
if (( JAVAC_MAJOR >= 21 )); then
    # Generated ANTLR parser constructors trigger JDK 21's conservative warning.
    LINT+=(-Xlint:-this-escape)
fi
javac -encoding UTF-8 "${LINT[@]}" -cp "$ANTLR" -d "$CLASSES" "${SOURCES[@]}"

cat > "$MANIFEST" <<'MANIFEST'
Manifest-Version: 1.0
Main-Class: mol.cli.MolCompiler
Class-Path: ../.tools/antlr-4.13.1-complete.jar

MANIFEST
jar --create --file "$COMPILER_JAR" --manifest "$MANIFEST" -C "$CLASSES" .
echo "Compiler classes: $CLASSES"
echo "Compiler JAR:     $COMPILER_JAR"
