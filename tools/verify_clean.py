"""Build and exercise only files present in an actual Git tree, in a fresh directory."""
from __future__ import annotations

import argparse
import io
from pathlib import Path
import subprocess
import sys
import tarfile
import tempfile


def checked(command: list[str], cwd: Path) -> None:
    result = subprocess.run(command, cwd=cwd, capture_output=True, text=True,
                            encoding="utf-8", errors="replace", timeout=300, check=False)
    print(result.stdout + result.stderr, end="")
    if result.returncode != 0:
        raise RuntimeError(f"exit {result.returncode}: {command}")


def main() -> int:
    sys.stdout.reconfigure(encoding="utf-8", errors="replace")
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--ref", required=True)
    parser.add_argument("--maven", action="store_true")
    parser.add_argument("--mysql", action="store_true", help="Run mandatory real database integration profile")
    parser.add_argument("--architecture", action="store_true", help="Check actual compiled module and SQL ownership boundaries")
    parser.add_argument("--distributed", action="store_true", help="Run isolated real JVM/HTTP/MySQL experiment after core verification")
    parser.add_argument("--repo", type=Path)
    args = parser.parse_args()
    if args.distributed and not (args.maven and args.mysql):
        parser.error("--distributed requires --maven --mysql and explicit isolated credentials")
    root = Path(__file__).resolve().parents[1]
    archive = subprocess.run(["git", "archive", "--format=tar", args.ref], cwd=root,
                             capture_output=True, check=True).stdout
    with tempfile.TemporaryDirectory(prefix="factoryos-clean-") as temp:
        clean = Path(temp)
        with tarfile.open(fileobj=io.BytesIO(archive)) as files:
            files.extractall(clean, filter="data")
        if args.maven:
            command = ["cmd", "/c", "mvnw.cmd", "-B", "verify"]
            if args.mysql:
                command.insert(-1, "-Pmysql")
            if args.repo:
                command.insert(-1, f"-Dmaven.repo.local={args.repo.resolve()}")
            checked(command, clean)
            classes = clean / "target/classes"
            if args.architecture:
                checked([sys.executable, "tools/verify_architecture.py", "--report", "target/architecture.json"], clean)
            if args.distributed:
                dependency_command = ["cmd", "/c", "mvnw.cmd", "-B", "dependency:build-classpath",
                                      "-Dmdep.outputFile=target/classpath.txt"]
                if args.repo:
                    dependency_command.insert(-2, f"-Dmaven.repo.local={args.repo.resolve()}")
                checked(dependency_command, clean)
                checked([sys.executable, "tools/verify_distributed.py", "--report-dir",
                         "target/distributed-evidence"], clean)
        else:
            classes = clean / "out/classes"
            classes.mkdir(parents=True)
            sources = sorted((clean / "src").rglob("*.java"))
            sources += sorted((clean / "test").rglob("*.java"))
            checked(["javac", "--release", "21", "-encoding", "UTF-8", "-Xlint:all",
                     "-Werror", "-d", str(classes), *map(str, sources)], clean)
            if (classes / "factoryos/ObjectRulesTest.class").exists():
                checked(["java", "-cp", str(classes), "factoryos.ObjectRulesTest"], clean)
        checked([sys.executable, "tools/verify_cli.py", "--classes", str(classes)], clean)
        print(f"PASS clean Git tree {args.ref}; source came only from git archive")
    return 0


if __name__ == "__main__":
    sys.exit(main())
