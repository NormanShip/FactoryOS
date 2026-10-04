"""Record real commands and source hashes; never synthesize a successful result."""
from __future__ import annotations

import argparse
from datetime import datetime, timezone
import hashlib
import json
from pathlib import Path
import subprocess
import sys


def main() -> int:
    # Windows控制台可能是GBK；真实子进程日志统一UTF-8，不因展示失败丢掉证据。
    sys.stdout.reconfigure(encoding="utf-8", errors="replace")
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--directory", required=True, type=Path)
    parser.add_argument("--name", required=True)
    parser.add_argument("command", nargs=argparse.REMAINDER)
    args = parser.parse_args()
    command = args.command[1:] if args.command[:1] == ["--"] else args.command
    if not command or not args.name.replace("-", "").isalnum():
        parser.error("a command and an alphanumeric check name are required")
    args.directory.mkdir(parents=True, exist_ok=True)
    started = datetime.now(timezone.utc).isoformat()
    head = subprocess.run(["git", "rev-parse", "HEAD"], capture_output=True,
                          text=True, check=False).stdout.strip()
    sources = {}
    for folder in ("src", "test", "fixtures", "tools", "experiments"):
        for path in sorted(Path(folder).rglob("*")):
            if path.is_file() and "__pycache__" not in path.parts:
                sources[path.as_posix()] = hashlib.sha256(path.read_bytes()).hexdigest()
    for name in ("pom.xml", ".java-version", "mvnw", "mvnw.cmd", "run.ps1", "serve.ps1", "test.ps1",
                 ".mvn/maven.config", ".mvn/wrapper/maven-wrapper.properties"):
        path = Path(name)
        if path.is_file():
            sources[name] = hashlib.sha256(path.read_bytes()).hexdigest()
    result = subprocess.run(command, capture_output=True, text=True, encoding="utf-8",
                            errors="replace", check=False, timeout=300)
    output = result.stdout + result.stderr
    (args.directory / f"{args.name}.txt").write_text(output, encoding="utf-8", newline="\n")
    metadata = {"started_utc": started, "finished_utc": datetime.now(timezone.utc).isoformat(),
                "cwd": str(Path.cwd()), "command": command, "baseline_commit": head,
                "working_source_sha256": sources, "exit_code": result.returncode,
                "result": "PASS" if result.returncode == 0 else "FAIL",
                "output": f"{args.name}.txt"}
    (args.directory / f"{args.name}.json").write_text(
        json.dumps(metadata, ensure_ascii=False, indent=2) + "\n", encoding="utf-8", newline="\n")
    print(output, end="")
    return result.returncode


if __name__ == "__main__":
    sys.exit(main())
