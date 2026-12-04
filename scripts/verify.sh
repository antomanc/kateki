#!/usr/bin/env bash
# The four deterministic gates for every change (see AGENTS.md → Checks).
# Runs sequentially on purpose: one Gradle invocation at a time keeps memory in check.
set -euo pipefail
cd "$(dirname "$0")/.."

step() { printf '\n== %s ==\n' "$1"; }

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
