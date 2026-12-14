#!/usr/bin/env bash
# The deterministic gates for every change (see AGENTS.md → Checks).
#   scripts/verify.sh          strings, then the four gates: lint, every unit test, screenshots, build
#   scripts/verify.sh --quick  strings, lint and the pure JVM modules' tests: a fast loop while working
# Runs sequentially on purpose: one Gradle invocation at a time keeps memory in check.
set -euo pipefail
cd "$(dirname "$0")/.."

step() { printf '\n== %s ==\n' "$1"; }

case "${1:-}" in
  "") quick=false ;;
  --quick) quick=true ;;
  *)
    echo "usage: scripts/verify.sh [--quick]" >&2
    exit 2
    ;;
esac

step "strings: the six strings.xml agree"
python3 scripts/check_strings.py

step "agent docs: AGENTS.md budget, model-agnostic, valid pointers"
python3 scripts/check_agent_docs.py

if $quick; then
  step "quick: ktlint + detekt, pure JVM module tests"
  ./gradlew ktlintCheck detekt :core:model:test :core:ai:test :core:nutrition:test :eval:test
  printf '\nQuick gates passed. Run scripts/verify.sh without --quick before calling work done.\n'
  exit 0
fi

step "1/4 lint: ktlint + detekt"
./gradlew ktlintCheck detekt

step "2/4 unit tests"
./gradlew testDebugUnitTest

step "3/4 screenshots: Roborazzi verify (Washi + Sumi, 360dp + 720dp)"
# Goldens live in app/src/test/screenshots. After an intended UI change run
# ./gradlew recordRoborazziDebug, inspect the PNGs, and commit them.
./gradlew verifyRoborazziDebug

step "4/4 build: assembleDebug"
./gradlew assembleDebug

printf '\nAll gates passed.\n'
