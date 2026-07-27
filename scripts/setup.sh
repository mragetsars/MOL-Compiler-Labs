#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
TOOLS="$ROOT/.tools"
ANTLR="$TOOLS/antlr-4.13.1-complete.jar"
JASMIN="$TOOLS/jasmin.jar"
ANTLR_URL="https://www.antlr.org/download/antlr-4.13.1-complete.jar"
ANTLR_SHA256="bc13a9c57a8dd7d5196888211e5ede657cb64a3ce968608697e4f668251a8487"

sha256_file() {
    if command -v sha256sum >/dev/null 2>&1; then
        sha256sum "$1" | awk '{print $1}'
    elif command -v shasum >/dev/null 2>&1; then
        shasum -a 256 "$1" | awk '{print $1}'
    else
        echo "error: sha256sum or shasum is required" >&2
        return 2
    fi
}

download_file() {
    local url="$1"
    local destination="$2"
    if command -v curl >/dev/null 2>&1; then
        curl --fail --location --retry 3 --output "$destination" "$url"
    elif command -v wget >/dev/null 2>&1; then
        wget --tries=3 --output-document="$destination" "$url"
    else
        echo "error: curl or wget is required to download dependencies" >&2
        return 2
    fi
}

command -v java >/dev/null 2>&1 || { echo "error: java was not found" >&2; exit 2; }
command -v javac >/dev/null 2>&1 || { echo "error: javac was not found" >&2; exit 2; }
command -v jar >/dev/null 2>&1 || { echo "error: jar was not found" >&2; exit 2; }
command -v python3 >/dev/null 2>&1 || { echo "error: python3 was not found" >&2; exit 2; }

JAVAC_VERSION="$(javac -version 2>&1 | awk '{print $2}')"
JAVAC_MAJOR="${JAVAC_VERSION%%.*}"
if [[ "$JAVAC_MAJOR" == "1" ]]; then
    JAVAC_MAJOR="$(printf '%s' "$JAVAC_VERSION" | cut -d. -f2)"
fi
if [[ ! "$JAVAC_MAJOR" =~ ^[0-9]+$ ]] || (( JAVAC_MAJOR < 17 )); then
    echo "error: JDK 17 or newer is required; found javac $JAVAC_VERSION" >&2
    exit 2
fi

mkdir -p "$TOOLS"
if [[ ! -f "$ANTLR" ]]; then
    temporary="$ANTLR.download"
    rm -f "$temporary"
    download_file "$ANTLR_URL" "$temporary"
    mv "$temporary" "$ANTLR"
fi
ACTUAL_ANTLR_SHA256="$(sha256_file "$ANTLR")"
if [[ "$ACTUAL_ANTLR_SHA256" != "$ANTLR_SHA256" ]]; then
    echo "error: ANTLR checksum mismatch" >&2
    echo "expected: $ANTLR_SHA256" >&2
    echo "actual:   $ACTUAL_ANTLR_SHA256" >&2
    exit 2
fi

echo "ANTLR ready: $ANTLR"
echo "JDK ready:   javac $JAVAC_VERSION"
echo "Python ready: $(python3 --version 2>&1)"

if [[ -n "${JASMIN_SOURCE:-}" ]]; then
    [[ -f "$JASMIN_SOURCE" ]] || { echo "error: JASMIN_SOURCE does not exist: $JASMIN_SOURCE" >&2; exit 2; }
    cp "$JASMIN_SOURCE" "$JASMIN"
fi

if [[ -f "$JASMIN" ]]; then
    echo "Jasmin ready: $JASMIN"
    echo "Jasmin SHA-256: $(sha256_file "$JASMIN")"
else
    echo "Jasmin is optional for fast tests and required for make verify/run."
    echo "Copy a compatible assembler to .tools/jasmin.jar or run:"
    echo "  JASMIN_SOURCE=/path/to/jasmin.jar make setup"
fi
