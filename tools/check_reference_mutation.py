#!/usr/bin/env python3
"""Prove the tests catch one specific failure-state bug, in a temporary copy only."""
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile

ROOT = Path(__file__).resolve().parents[1]
BEFORE = '''        if (requestedPieces > availablePieces) {
            throw new InsufficientStockException(
                    materialCode, availablePieces, requestedPieces);
        }
        availablePieces -= requestedPieces;'''
AFTER = '''        int beforeIssue = availablePieces;
        availablePieces -= requestedPieces;
        if (requestedPieces > beforeIssue) {
            throw new InsufficientStockException(
                    materialCode, beforeIssue, requestedPieces);
        }'''


def main() -> int:
    javac, java = shutil.which("javac"), shutil.which("java")
    if not javac or not java:
        raise RuntimeError("JDK 21 or newer is required; mutation check was NOT_RUN")
    reference = ROOT / "reference-style"
    with tempfile.TemporaryDirectory(prefix="factoryos-mutation-") as temp:
        work = Path(temp)
        shutil.copytree(reference / "src", work / "src")
        shutil.copytree(reference / "test", work / "test")
        inventory = work / "src/factoryos/example/Inventory.java"
        text = inventory.read_text(encoding="utf-8")
        if text.count(BEFORE) != 1:
            raise RuntimeError("Source changed; review mutation instead of guessing a replacement")
        inventory.write_text(text.replace(BEFORE, AFTER), encoding="utf-8", newline="\n")
        classes = work / "classes"
        classes.mkdir()
        sources = sorted((work / "src").rglob("*.java"))
        sources += sorted((work / "test").rglob("*.java"))
        compiled = subprocess.run(
            [javac, "--release", "21", "-encoding", "UTF-8", "-Xlint:all", "-Werror",
             "-d", str(classes), *map(str, sources)],
            capture_output=True, text=True, encoding="utf-8", timeout=45, check=False)
        if compiled.returncode != 0:
            raise RuntimeError("Mutation did not compile; this is not a detected business bug\n"
                               + compiled.stdout + compiled.stderr)
        tested = subprocess.run(
            [java, "-cp", str(classes), "factoryos.example.InventoryTest"],
            capture_output=True, text=True, encoding="utf-8", timeout=45, check=False)
        print("Mutation: change stock first, then reject insufficient stock")
        print(f"Compilation exit: {compiled.returncode}")
        print(f"Mutated test exit: {tested.returncode}")
        print(tested.stdout, end="")
        print(tested.stderr, end="")
        if (tested.returncode == 0 or "Expected 80 but was -1" not in tested.stderr
                or "rejectedIssuePreservesState" not in tested.stderr):
            raise RuntimeError("Expected failure-state assertion did not detect this mutation")
        print("PASS this mutation was detected by the state assertion; originals unchanged")
        return 0


if __name__ == "__main__":
    try:
        sys.exit(main())
    except (OSError, RuntimeError, subprocess.TimeoutExpired) as error:
        print(f"FAIL {error}", file=sys.stderr)
        sys.exit(1)
