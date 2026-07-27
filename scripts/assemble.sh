#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
JASMIN_JAR="${JASMIN_JAR:-$ROOT/.tools/jasmin.jar}"
if (( $# != 1 )); then
    echo "Usage: $0 <jasmin-output-directory>" >&2
    exit 2
fi
OUTPUT_DIR="$(cd "$1" 2>/dev/null && pwd)" || { echo "error: output directory not found: $1" >&2; exit 2; }
[[ -f "$JASMIN_JAR" ]] || { echo "error: Jasmin assembler not found at $JASMIN_JAR" >&2; exit 2; }
shopt -s nullglob
FILES=("$OUTPUT_DIR"/*.j)
(( ${#FILES[@]} > 0 )) || { echo "error: no .j files in $OUTPUT_DIR" >&2; exit 2; }
(cd "$OUTPUT_DIR" && java -jar "$JASMIN_JAR" ./*.j)
echo "Class files: $OUTPUT_DIR"
