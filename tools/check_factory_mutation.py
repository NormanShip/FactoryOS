#!/usr/bin/env python3
"""Check the CLI suite detects one removed stock guard in a temporary source copy.

This is one controlled mutation experiment, not a mutation coverage measurement.
The original source is compiled and checked first; a compiler failure never counts
as detection of the business bug.
"""
from __future__ import annotations

import argparse
import hashlib
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile

from verify_cli import ROOT, assert_cli_result, run_scenario, scenarios

E00_GUARD = "if (requiredRaw > availableRaw)"
OBJECT_GUARD = "if (requestedPieces > availablePieces)"
MUTATION = "if (false)"


def source_hashes(source: Path) -> dict[str, str]:
    return {str(path.relative_to(source)): hashlib.sha256(path.read_bytes()).hexdigest()
            for path in sorted(source.rglob("*.java"))}


def compile_sources(source: Path, classes: Path, javac: str, classpath: str) -> None:
    sources = sorted(source.rglob("*.java"))
    if not sources:
        raise RuntimeError("FactoryOS Java sources are missing")
    classes.mkdir(exist_ok=True)
    compiled = subprocess.run(
        [javac, "--release", "21", "-encoding", "UTF-8", "-Xlint:all", "-Werror",
         "-cp", classpath or str(classes), "-d", str(classes), *map(str, sources)],
        capture_output=True, text=True, encoding="utf-8", timeout=45, check=False)
    if compiled.returncode != 0:
        raise RuntimeError("Compilation failed; a compiler failure does not detect a business bug\n"
                           + compiled.stdout + compiled.stderr)


def remove_stock_guard(source: Path) -> tuple[str, str]:
    inventory = source / "factoryos" / "domain" / "Inventory.java"
    if inventory.is_file():
        target, guard = inventory, OBJECT_GUARD
    else:
        target, guard = source / "factoryos" / "FactoryOS.java", E00_GUARD
    text = target.read_text(encoding="utf-8")
    if text.count(guard) != 1:
        raise RuntimeError("Expected exactly one stock guard; review the mutation after source evolution")
    # In E01, both ProductionTask's preflight and Inventory.issue use this guard.
    target.write_text(text.replace(guard, MUTATION), encoding="utf-8", newline="\n")
    return target.name, guard


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--java", default="java", help="Java executable (default: PATH java)")
    parser.add_argument("--javac", default="javac", help="Java compiler (default: PATH javac)")
    parser.add_argument("--classpath", help="Fixed runtime dependencies; defaults to target/classpath.txt if present")
    args = parser.parse_args()
    dependency_file = ROOT / "target" / "classpath.txt"
    classpath = args.classpath if args.classpath is not None else (
        dependency_file.read_text().strip() if dependency_file.is_file() else "")
    java, javac = shutil.which(args.java), shutil.which(args.javac)
    if java is None or javac is None:
        parser.error("--java and --javac must identify installed JDK executables")
    source = ROOT / "src" / "main" / "java"
    before = source_hashes(source)
    cases = scenarios()
    refusal = next(case for case in cases if case.name == "refusal_preserves_state")
    with tempfile.TemporaryDirectory(prefix="factoryos-guard-mutation-") as temporary:
        work = Path(temporary)
        copied_source = work / "src"
        shutil.copytree(source, copied_source)
        classes = work / "classes"
        compile_sources(copied_source, classes, javac, classpath)
        for case in cases:
            run_scenario(case, classes, java)
        print(f"PASS original source: {len(cases)} CLI scenarios; compiler --release 21 -Xlint:all -Werror")

        mutated_file, guard = remove_stock_guard(copied_source)
        compile_sources(copied_source, classes, javac, classpath)
        print(f"Mutation in temporary {mutated_file}: {guard} -> {MUTATION}")
        print("PASS mutated source compiles; compiler failure is excluded as the detection signal")
        mutated = subprocess.run(
            [java, "-Dfile.encoding=UTF-8", "-cp", str(classes), "factoryos.FactoryOS"],
            cwd=work, input=refusal.commands, capture_output=True, text=True, encoding="utf-8",
            timeout=15, check=False)
        try:
            assert_cli_result(refusal, mutated)
        except AssertionError as failure:
            if ("OK production TOO-MUCH COMPLETED\n" not in mutated.stdout
                    or "STOCK WOOD-BOARD -1\n" not in mutated.stdout
                    or "STOCK SHELF 91\n" not in mutated.stdout
                    or "PRODUCTION TOO-MUCH SHELF WOOD-BOARD 81 1 COMPLETED\n" not in mutated.stdout):
                raise RuntimeError("Suite failed, but the intended insufficient-stock mutation was not demonstrated") from failure
            print(f"PASS refusal_preserves_state detects this mutation: {failure}")
            print("Observed mutated state: WOOD-BOARD=-1; SHELF=91; TOO-MUCH=COMPLETED")
        else:
            raise RuntimeError("The refusal scenario did not detect the removed stock guard")
    if source_hashes(source) != before:
        raise RuntimeError("Original Java source changed during the experiment; inspect the workspace")
    print("PASS original Java source hashes unchanged; temporary source and classes cleaned")
    print("SCOPE: this one stock-guard mutation was detected; no claim of exhaustive mutation coverage")
    return 0


if __name__ == "__main__":
    try:
        sys.exit(main())
    except (AssertionError, OSError, RuntimeError, subprocess.TimeoutExpired) as error:
        print(f"FAIL {error}", file=sys.stderr)
        sys.exit(1)
