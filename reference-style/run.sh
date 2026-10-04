#!/usr/bin/env bash
set -euo pipefail

root="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
build="$(mktemp -d "${TMPDIR:-/tmp}/factoryos-style.XXXXXXXX")"
trap 'rm -rf -- "$build"' EXIT
mkdir -p "$build/classes"

javac --release 21 -encoding UTF-8 -Xlint:all -Werror -d "$build/classes" \
    "$root/src/factoryos/example/Inventory.java" \
    "$root/src/factoryos/example/InsufficientStockException.java" \
    "$root/src/factoryos/example/InventoryDemo.java" \
    "$root/test/factoryos/example/InventoryTest.java"
java -cp "$build/classes" factoryos.example.InventoryTest
java -cp "$build/classes" factoryos.example.InventoryDemo > "$build/actual-output.txt"
diff -u "$root/expected-output.txt" "$build/actual-output.txt"
cat "$build/actual-output.txt"
printf '%s\n' 'PASS golden output'
