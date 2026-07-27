#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
for script in "$ROOT"/scripts/*.sh; do
    bash -n "$script"
done
python3 -m py_compile "$ROOT/tests/codegen/run_tests.py"
if git -C "$ROOT" rev-parse --is-inside-work-tree >/dev/null 2>&1; then
    git -C "$ROOT" diff --check
fi
bash "$ROOT/scripts/build.sh" >/dev/null
echo "Lint summary: shell syntax, Python syntax, whitespace, and strict javac checks passed"
