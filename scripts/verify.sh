#!/usr/bin/env bash
# The deterministic gates for every change (see AGENTS.md → Checks).
#   scripts/verify.sh          strings, then the four gates: lint, every unit test, screenshots, build
#   scripts/verify.sh --quick  strings, lint and the pure JVM modules' tests: a fast loop while working
# One build at a time. Run app unit tests with Roborazzi verification in the same test JVM.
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

step "offline food translations"
python3 scripts/test_translate_usda.py
python3 scripts/translate_usda.py --check

if $quick; then
  step "quick: ktlint + detekt, pure JVM module tests"
  ./gradlew ktlintCheck detekt :core:model:test :core:ai:test :core:nutrition:test :core:sync:test :mcp:test :eval:test
  printf '\nQuick gates passed. Run scripts/verify.sh without --quick before calling work done.\n'
  exit 0
fi

step "1/4 lint: ktlint + detekt"
./gradlew ktlintCheck detekt

step "2–3/4 unit tests and Roborazzi verification (Washi + Sumi, 360dp + 720dp)"
# Both tasks use :app:testDebugUnitTest. Request them together so every test runs once.
# After an intended UI change run ./gradlew recordRoborazziDebug and inspect the PNGs.
./gradlew testDebugUnitTest verifyRoborazziDebug

step "4/4 build: assembleDebug"
./gradlew assembleDebug

printf '\nAll gates passed.\n'
