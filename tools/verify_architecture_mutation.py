"""Compile an isolated real forbidden dependency and require the architecture gate to reject it."""
from __future__ import annotations

import hashlib
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile

ROOT = Path(__file__).resolve().parents[1]


def main() -> None:
    original = ROOT / "src/main/java/factoryos/domain/Inventory.java"
    before = hashlib.sha256(original.read_bytes()).hexdigest()
    dependencies = (ROOT / "target/classpath.txt").read_text(encoding="utf-8").strip()
    with tempfile.TemporaryDirectory(prefix="factoryos-forbidden-edge-") as directory:
        isolated = Path(directory)
        shutil.copytree(ROOT / "src/main/java", isolated / "src/main/java")
        shutil.copytree(ROOT / "target/classes", isolated / "target/classes")
        changed = isolated / original.relative_to(ROOT)
        source = changed.read_text(encoding="utf-8")
        declaration = "public final class Inventory {"
        if source.count(declaration) != 1:
            raise AssertionError("one concrete Inventory class is required")
        changed.write_text(source.replace(declaration, declaration
                           + "\n    private final java.sql.Connection forbiddenArchitecture = null;"), encoding="utf-8")
        classes = isolated / "target/classes"
        compiled = subprocess.run(["javac", "--release", "21", "-encoding", "UTF-8", "-Xlint:all", "-Werror",
                                   "-cp", str(classes) + os.pathsep + dependencies, "-d", str(classes), str(changed)],
                                  capture_output=True, text=True, encoding="utf-8", timeout=30, check=False)
        if compiled.returncode != 0:
            raise AssertionError("mutation must actually compile: " + compiled.stdout + compiled.stderr)
        report = isolated / "architecture.json"
        checked = subprocess.run([sys.executable, str(ROOT / "tools/verify_architecture.py"),
                                  "--root", str(isolated), "--classes", str(classes), "--report", str(report)],
                                 capture_output=True, text=True, encoding="utf-8", timeout=30, check=False)
        evidence = json.loads(report.read_text(encoding="utf-8"))
        detected = [entry for entry in evidence["violations"]
                    if entry["source"] == "factoryos.domain.Inventory" and entry["target"] == "java.sql.Connection"]
        if checked.returncode != 1 or evidence["status"] != "FAIL" or not detected:
            raise AssertionError("actual compiled forbidden dependency was not detected: " + checked.stdout + checked.stderr)
        print("PASS isolated real Java21 compilation; jdeps detected Inventory -> java.sql.Connection; default source unchanged")
    if hashlib.sha256(original.read_bytes()).hexdigest() != before:
        raise AssertionError("default source changed during isolation")


if __name__ == "__main__":
    main()
