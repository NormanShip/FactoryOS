"""Change two response labels in isolation and check what survives a restart."""
import argparse
import os
from pathlib import Path
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
APPLICATION = Path("src/main/java/factoryos/application")
CLASSES = ROOT / "target/classes"
BEFORE = "c769f6f431fc52b49c5431da01dea3998906d399"


def source_for(name: str, baseline: bool) -> str:
    path = APPLICATION / f"{name}.java"
    if baseline:
        return subprocess.check_output(["git", "show", f"{BEFORE}:{path.as_posix()}"],
                                       cwd=ROOT, encoding="utf-8", timeout=15)
    return (ROOT / path).read_text(encoding="utf-8")


def change_labels(source: str) -> str:
    changes = {
        '"OK stock "': '"UPDATED stock "',
        '"STOCK " + code + " ON_HAND "': '"OK INVENTORY " + code + " ON_HAND "',
    }
    for old, new in changes.items():
        if source.count(old) != 1:
            raise AssertionError(f"review experiment after protocol change: expected one {old}")
        source = source.replace(old, new)
    return source


def verify_journal_boundary(*, baseline: bool = False) -> None:
    # The CLI and file adapter are identical in both runs. Recompile the four affected application classes.
    with tempfile.TemporaryDirectory(prefix="factoryos-journal-") as work:
        folder = Path(work)
        files = []
        for name in ("Commands", "CommandOutcome", "FactoryApplication", "FactoryReplay"):
            source = source_for(name, baseline)
            path = folder / f"{name}.java"
            path.write_text(change_labels(source) if name == "Commands" else source, encoding="utf-8")
            files.append(str(path))
        subprocess.run(["javac", "--release", "21", "-encoding", "UTF-8", "-cp", str(CLASSES),
                        "-d", work, *files], check=True, timeout=30)
        journal = folder / "stock.txt"
        command = ["java", "-cp", os.pathsep.join((work, str(CLASSES))), "factoryos.FactoryOS",
                   "--file", str(journal)]

        def run(lines: str) -> list[str]:
            result = subprocess.run(command, cwd=work, input=lines, check=True, timeout=15,
                                    text=True, encoding="utf-8", capture_output=True)
            return result.stdout.splitlines()

        first = run("material add WOOD RAW\nstock safety WOOD 3\nstock detail WOOD\n")
        restarted = run("stock detail WOOD\n")
        saved = journal.read_text(encoding="utf-8").splitlines()[1:]
        safety = 0 if baseline else 3
        expected = f"OK INVENTORY WOOD ON_HAND 0 SAFETY {safety} RESERVED 0 FREE 0"
        facts = ["stock detail WOOD"] * 2 if baseline else ["stock safety WOOD 3"]
        if (first != ["OK material WOOD RAW", "UPDATED stock WOOD SAFETY 3", expected]
                or restarted != [expected] or saved != ["material add WOOD RAW", *facts]):
            raise AssertionError(f"unexpected journal experiment: {first=}, {restarted=}, {saved=}")
        label = "REPRODUCED old defect" if baseline else "PASS changed labels"
        print(f"{label}: safety after restart={safety}, journal={saved}")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--compare", action="store_true", help="also reproduce the c769f6f behavior from Git")
    if parser.parse_args().compare:
        verify_journal_boundary(baseline=True)
    verify_journal_boundary()
