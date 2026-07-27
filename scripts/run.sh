#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
if (( $# < 1 || $# > 2 )); then echo "Usage: $0 <source.mol> [working-directory]" >&2; exit 2; fi
SOURCE="$1"
WORK="${2:-$ROOT/build/run}"
[[ -f "$SOURCE" ]] || { echo "error: source file not found: $SOURCE" >&2; exit 2; }
SOURCE="$(cd "$(dirname "$SOURCE")" && pwd)/$(basename "$SOURCE")"
"$ROOT/scripts/build.sh"
rm -rf "$WORK"
mkdir -p "$WORK"
"$ROOT/scripts/compile.sh" "$SOURCE" "$WORK"
"$ROOT/scripts/assemble.sh" "$WORK"
java -verify -cp "$WORK" Main
