#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
if (( $# < 1 || $# > 2 )); then echo "Usage: $0 <source.mol> [output-directory]" >&2; exit 2; fi
SOURCE="$1"
OUTPUT="${2:-$ROOT/codeGenOutput}"
[[ -f "$SOURCE" ]] || { echo "error: source file not found: $SOURCE" >&2; exit 2; }
[[ -f "$ROOT/build/classes/mol/cli/MolCompiler.class" ]] || bash "$ROOT/scripts/build.sh"
java -cp "$ROOT/build/classes:$ROOT/.tools/antlr-4.13.1-complete.jar" mol.cli.MolCompiler "$SOURCE" "$OUTPUT"
