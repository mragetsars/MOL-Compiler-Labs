#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
TOOLS="$ROOT/.tools"
ANTLR="$TOOLS/antlr-4.13.1-complete.jar"
mkdir -p "$TOOLS"
if [[ ! -f "$ANTLR" ]]; then
    URL="https://www.antlr.org/download/antlr-4.13.1-complete.jar"
    if command -v curl >/dev/null 2>&1; then
        curl -fL "$URL" -o "$ANTLR"
    elif command -v wget >/dev/null 2>&1; then
        wget -O "$ANTLR" "$URL"
    else
        echo "error: curl or wget is required to download ANTLR" >&2
        exit 2
    fi
fi
EXPECTED="bc13a9c57a8dd7d5196888211e5ede657cb64a3ce968608697e4f668251a8487"
ACTUAL="$(sha256sum "$ANTLR" | awk '{print $1}')"
[[ "$ACTUAL" == "$EXPECTED" ]] || { echo "error: ANTLR checksum mismatch" >&2; exit 2; }
echo "ANTLR ready: $ANTLR"
