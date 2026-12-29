"""Check forbidden dependencies and the separation between display text and business history."""
from __future__ import annotations

import hashlib
import json
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile

from verify_journal_boundary import verify_journal_boundary

ROOT = Path(__file__).resolve().parents[1]
DOMAIN = Path("src/main/java/factoryos/domain")
MUTATIONS = (
    ("Inventory", "java.sql.Connection", ("PURE_RULES",)),
    ("ProductionTask", "factoryos.domain.Inventory", ("INVENTORY_BOUNDARY", "BUSINESS_DEPENDENCY")),
    ("PurchaseOrder", "factoryos.domain.StockTransfer", ("BUSINESS_DEPENDENCY",)),
)


def source_hashes() -> dict[str, str]:
    return {name: hashlib.sha256((ROOT / DOMAIN / f"{name}.java").read_bytes()).hexdigest()
            for name, _, _ in MUTATIONS}


def main() -> None:
    before = source_hashes()
    with tempfile.TemporaryDirectory(prefix="factoryos-forbidden-edge-") as directory:
        isolated = Path(directory)
        shutil.copytree(ROOT / "src/main/java", isolated / "src/main/java")
        shutil.copytree(ROOT / "target/classes", isolated / "target/classes")
        changed = []
        for name, target, _ in MUTATIONS:
            path = isolated / DOMAIN / f"{name}.java"
            source = path.read_text(encoding="utf-8")
            declaration = f"public final class {name} {{"
            if source.count(declaration) != 1:
                raise AssertionError(f"one concrete {name} class is required")
            field = f"\n    private final {target} forbiddenArchitecture = null;"
            path.write_text(source.replace(declaration, declaration + field), encoding="utf-8")
            changed.append(str(path))
        classes = isolated / "target/classes"
        compiled = subprocess.run(["javac", "--release", "21", "-encoding", "UTF-8", "-Xlint:all", "-Werror",
                                   "-cp", str(classes), "-d", str(classes), *changed],
                                  capture_output=True, text=True, encoding="utf-8", timeout=30, check=False)
        if compiled.returncode != 0:
            raise AssertionError("mutation must actually compile: " + compiled.stdout + compiled.stderr)
        report = isolated / "architecture.json"
        checked = subprocess.run([sys.executable, str(ROOT / "tools/verify_architecture.py"),
                                  "--root", str(isolated), "--classes", str(classes), "--report", str(report)],
                                 capture_output=True, text=True, encoding="utf-8", timeout=30, check=False)
        evidence = json.loads(report.read_text(encoding="utf-8"))
        detected = {(entry["source"], entry["target"], entry["rule"]) for entry in evidence["violations"]}
        expected = {(f"factoryos.domain.{name}", target, rule) for name, target, rules in MUTATIONS for rule in rules}
        if checked.returncode != 1 or evidence["status"] != "FAIL" or detected != expected:
            raise AssertionError(f"expected {expected}, detected {detected}: " + checked.stdout + checked.stderr)
    if source_hashes() != before:
        raise AssertionError("default source changed during isolation")
    for name, target, rules in MUTATIONS:
        print(f"PASS isolated Java21 compilation; jdeps detected {name} -> {target} ({', '.join(rules)})")


if __name__ == "__main__":
    main()
    verify_journal_boundary()
