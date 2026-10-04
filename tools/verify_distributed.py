"""Compile the isolated Java 21 experiment and run real JVM/HTTP/MySQL fault scenarios."""
from __future__ import annotations

import argparse
from datetime import datetime, timezone
import hashlib
import json
import os
from pathlib import Path
import queue
import re
import shutil
import signal
import subprocess
import sys
import threading
import time

ROOT = Path(__file__).resolve().parents[1]
MAIN_SOURCE = ROOT / "experiments/distributed/src/main/java"
TEST_SOURCE = ROOT / "experiments/distributed/src/test/java"
MAIN_OUTPUT = ROOT / "target/distributed-main"
TEST_OUTPUT = ROOT / "target/distributed-test"


def sha256(path: Path) -> str:
    return hashlib.sha256(path.read_bytes()).hexdigest()


def hashes(root: Path, extension: str) -> dict[str, str]:
    return {str(path.relative_to(ROOT)).replace("\\", "/"): sha256(path)
            for path in sorted(root.rglob("*" + extension))}


def owned_report_directory(path: Path) -> Path:
    resolved = path.resolve()
    if not resolved.is_relative_to(ROOT.resolve()):
        raise ValueError("experiment reports must stay inside the current workspace")
    resolved.mkdir(parents=True, exist_ok=True)
    return resolved


def main() -> int:
    sys.stdout.reconfigure(encoding="utf-8", errors="replace")
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--compile-only", action="store_true")
    parser.add_argument("--report-dir", type=Path, default=Path("reports/E12/distributed"))
    parser.add_argument("--timeout", type=int, default=240, help="Whole coordinator deadline in seconds, 30..300")
    args = parser.parse_args()
    if not 30 <= args.timeout <= 300:
        parser.error("timeout must be in 30..300 seconds")
    report_dir = owned_report_directory(args.report_dir)
    java = shutil.which("java")
    javac = shutil.which("javac")
    if java is None or javac is None:
        parser.error("a real JDK 21 java and javac must be on this process PATH")
    dependency_file = ROOT / "target/classpath.txt"
    core = ROOT / "target/classes"
    if not dependency_file.is_file() or not (core / "factoryos/FactoryOS.class").is_file():
        parser.error("build the real core and target/classpath.txt before compiling the experiment")
    classpath = str(core) + os.pathsep + dependency_file.read_text(encoding="utf-8").strip()
    windows_flags = getattr(subprocess, "CREATE_NO_WINDOW", 0) if os.name == "nt" else 0
    report: dict[str, object] = {
        "startedAt": datetime.now(timezone.utc).isoformat(),
        "status": "NOT_RUN", "skipped": 0, "commands": [], "checks": None,
        "sourceHashes": hashes(MAIN_SOURCE, ".java") | hashes(TEST_SOURCE, ".java"),
        "coreClassHashes": hashes(core, ".class"), "processes": [],
    }

    def save_report() -> None:
        (report_dir / "summary.json").write_text(json.dumps(report, ensure_ascii=False, indent=2) + "\n",
                                                encoding="utf-8")

    def execute(command: list[str], log_name: str, timeout: int = 60) -> subprocess.CompletedProcess[str]:
        entry = {"argv": command, "exit": None, "log": log_name}
        commands = report["commands"]
        assert isinstance(commands, list)
        commands.append(entry)
        result = subprocess.run(command, cwd=ROOT, capture_output=True, text=True, encoding="utf-8",
                                errors="replace", timeout=timeout, creationflags=windows_flags, check=False)
        entry["exit"] = result.returncode
        (report_dir / log_name).write_text(result.stdout + result.stderr, encoding="utf-8")
        print(result.stdout + result.stderr, end="")
        if result.returncode != 0:
            raise RuntimeError(f"actual command failed with exit {result.returncode}; see {log_name}")
        return result

    try:
        if not (ROOT / "target").resolve().is_relative_to(ROOT.resolve()):
            raise RuntimeError("refusing an experiment target redirected outside the workspace")
        version = execute([javac, "-version"], "javac-version.log")
        if re.fullmatch(r"javac 21(?:\.[^\s]+)?\s*", version.stdout.strip() or version.stderr.strip()) is None:
            raise RuntimeError("the distributed teaching experiment requires JDK 21")
        runtime_version = execute([java, "-version"], "java-version.log")
        if re.search(r'\bversion "21(?:\.[^"]+)?"', runtime_version.stdout + runtime_version.stderr) is None:
            raise RuntimeError("both compilation and experiment execution require JDK 21")
        for source, output, dependency, log_name in (
                (MAIN_SOURCE, MAIN_OUTPUT, classpath, "compile-main.log"),
                (TEST_SOURCE, TEST_OUTPUT, str(MAIN_OUTPUT) + os.pathsep + classpath, "compile-test.log")):
            files = sorted(source.rglob("*.java"))
            if not files:
                raise RuntimeError(f"missing actual experiment sources: {source.relative_to(ROOT)}")
            # 仅清理本运行器固定的target子目录；绝不删除用户计算得到的路径。
            if output.exists():
                if output.is_symlink() or output.resolve().parent != (ROOT / "target").resolve() \
                        or not output.resolve().is_relative_to(ROOT.resolve()):
                    raise RuntimeError("refusing an unexpected experiment output target")
                shutil.rmtree(output)
            output.mkdir(parents=True)
            execute([javac, "--release", "21", "-encoding", "UTF-8", "-Xlint:all", "-Werror",
                     "--add-modules", "jdk.httpserver", "-cp", dependency, "-d", str(output),
                     *map(str, files)], log_name)
        report["mainClassHashes"] = hashes(MAIN_OUTPUT, ".class")
        report["testClassHashes"] = hashes(TEST_OUTPUT, ".class")
        if args.compile_only:
            report["status"] = "COMPILE_PASS"
            report["execution"] = "NOT_RUN"
            print("PASS actual isolated main/test Java 21 compilation; database experiments NOT_RUN")
            return 0

        command = [java, "-Dfile.encoding=UTF-8", "--add-modules", "jdk.httpserver", "-cp",
                   str(TEST_OUTPUT) + os.pathsep + str(MAIN_OUTPUT) + os.pathsep + classpath,
                   "factoryos.experiment.distributed.DistributedExperiment"]
        entry = {"argv": command, "exit": None, "log": "coordinator.log"}
        commands = report["commands"]
        assert isinstance(commands, list)
        commands.append(entry)
        process = subprocess.Popen(command, cwd=ROOT, stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
                                   text=True, encoding="utf-8", errors="replace", creationflags=windows_flags,
                                   start_new_session=(os.name != "nt"))
        assert process.stdout is not None
        lines: queue.Queue[str | None] = queue.Queue(maxsize=512)
        reader_error: list[Exception] = []

        def read_output() -> None:
            try:
                assert process.stdout is not None
                for line in process.stdout:
                    if len(line) > 32768:
                        raise RuntimeError("coordinator emitted an oversized diagnostic line")
                    lines.put(line, timeout=10)
            except Exception as error:
                reader_error.append(error)
            finally:
                try:
                    lines.put(None, timeout=10)
                except queue.Full:
                    pass

        reader = threading.Thread(target=read_output, daemon=True)
        reader.start()
        deadline = time.monotonic() + args.timeout
        observed_checks = 0
        observed_scenarios = 0
        observed_children: dict[int, dict[str, object]] = {}
        result: dict[str, int] | None = None
        try:
            with (report_dir / "coordinator.log").open("w", encoding="utf-8") as log:
                while True:
                    remaining = deadline - time.monotonic()
                    if remaining <= 0:
                        raise TimeoutError("actual distributed coordinator exceeded its whole-run deadline")
                    try:
                        line = lines.get(timeout=min(remaining, 10))
                    except queue.Empty:
                        if reader_error:
                            raise RuntimeError("coordinator output reader failed") from reader_error[0]
                        continue
                    if line is None:
                        break
                    log.write(line)
                    log.flush()
                    print(line, end="", flush=True)
                    start = re.fullmatch(r"PROCESS_START pid=([0-9]+) main=(\S+)\s*", line)
                    end = re.fullmatch(r"PROCESS_EXIT pid=([0-9]+) exit=(-?[0-9]+) action=(\S+)\s*", line)
                    if start:
                        pid = int(start.group(1))
                        if pid in observed_children:
                            raise RuntimeError("a child PID was reused without an explicit ownership boundary")
                        observed_children[pid] = {"pid": pid, "main": start.group(2), "exit": None}
                    if end:
                        child = observed_children.get(int(end.group(1)))
                        if child is None or child["exit"] is not None:
                            raise RuntimeError("child exit did not match one real owned start")
                        child["exit"] = int(end.group(2))
                        child["action"] = end.group(3)
                    if line.startswith("CHECK "):
                        if not line.rstrip().endswith(" PASS"):
                            raise RuntimeError("an actual experiment assertion failed")
                        observed_checks += 1
                    if line.startswith("SCENARIO_PASS "):
                        observed_scenarios += 1
                    if line.startswith("RESULT "):
                        if result is not None:
                            raise RuntimeError("duplicate experiment result")
                        result = json.loads(line[len("RESULT "):])
                remaining = max(1, deadline - time.monotonic())
                entry["exit"] = process.wait(timeout=remaining)
                reader.join(timeout=5)
                if reader.is_alive() or reader_error:
                    raise RuntimeError("coordinator output was not fully collected")
                if entry["exit"] != 0 or result is None:
                    raise RuntimeError(f"coordinator did not pass: exit={entry['exit']}")
                expected = {"checks": observed_checks, "scenarios": observed_scenarios, "skipped": 0,
                            "childJvmCount": len(observed_children)}
                if result != expected or observed_checks == 0 or observed_scenarios == 0:
                    raise RuntimeError("summary differed from the actual checks/processes observed")
                if len(observed_children) < 2 or any(child["exit"] is None for child in observed_children.values()):
                    raise RuntimeError("independent child JVMs did not all have actual exits")
                report.update(status="PASS", checks=observed_checks, scenarios=observed_scenarios,
                              coordinatorPid=process.pid, coordinatorExit=entry["exit"])
        finally:
            # 超时只终止本次创建的协调进程树；不寻找、停止其它java/MySQL进程。
            if process.poll() is None:
                if os.name == "nt":
                    subprocess.run(["taskkill", "/PID", str(process.pid), "/T", "/F"], capture_output=True,
                                   timeout=20, creationflags=windows_flags, check=False)
                else:
                    os.killpg(process.pid, signal.SIGKILL)
                process.wait(timeout=20)
            entry["exit"] = process.returncode
            report["processes"] = list(observed_children.values())
            process.stdout.close()
        print(f"PASS actual distributed checks={observed_checks} scenarios={observed_scenarios}"
              f" receiverJvms={len(observed_children)} skipped=0")
        return 0
    except Exception as failure:
        report["status"] = "FAIL"
        report["failure"] = str(failure)
        print(f"FAIL {failure}", file=sys.stderr)
        return 1
    finally:
        report["finishedAt"] = datetime.now(timezone.utc).isoformat()
        save_report()


if __name__ == "__main__":
    sys.exit(main())
