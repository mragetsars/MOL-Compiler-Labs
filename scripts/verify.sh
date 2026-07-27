#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
bash "$ROOT/scripts/test_frontend.sh"
python3 "$ROOT/tests/codegen/run_tests.py" --require-jasmin
