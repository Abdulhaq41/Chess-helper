#!/usr/bin/env bash
set -euo pipefail
root="$(cd "$(dirname "$0")/.." && pwd)"
output="$(realpath -m "$1")"
cd "$root"
engine=app/build/stockfish/assets/stockfish
test -s "$engine/stockfish-17.1.tar.gz"
mkdir -p "$(dirname "$output")"
tar -czf "$output" -C "$root" \
    LICENSE README.md artwork scripts gradle gradlew gradlew.bat \
    settings.gradle.kts build.gradle.kts gradle.properties .gitignore .github app/build.gradle.kts app/src \
    -C "$root/$engine" stockfish-17.1.tar.gz Copying.txt nn-1c0000000000.nnue nn-37f18f62d772.nnue
