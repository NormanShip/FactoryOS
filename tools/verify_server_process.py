"""Start one real server JVM, check HTTP, then terminate only that owned process."""
from __future__ import annotations

import argparse
import os
from pathlib import Path
import socket
import subprocess
import sys
import tempfile
import time

ROOT = Path(__file__).resolve().parents[1]


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--main", default="factoryos.http.ServletServer")
    parser.add_argument("--boot", action="store_true")
    parser.add_argument("--jar", type=Path, help="Verify an actual executable artifact instead of class directories")
    parser.add_argument("--server-arg", action="append", default=[], help="An explicit non-secret server setting (use --server-arg=--key=value)")
    parser.add_argument("--inspect-only", action="store_true")
    parser.add_argument("--workflow", action="store_true")
    parser.add_argument("--requests", action="store_true")
    parser.add_argument("--http-check", default="tools/verify_http.py", help="A local HTTP verifier accepting --base-url")
    args = parser.parse_args()
    with socket.socket() as reservation:
        reservation.bind(("127.0.0.1", 0))
        port = reservation.getsockname()[1]
    classpath = str(ROOT / "target/classes") + os.pathsep + (ROOT / "target/classpath.txt").read_text().strip()
    arguments = ([f"--server.port={port}"] if args.boot else [str(port)]) + args.server_arg
    entrance = ["-jar", str(args.jar.resolve())] if args.jar else ["-cp", classpath, args.main]
    with tempfile.TemporaryFile() as log:
        process = subprocess.Popen(["java", *entrance, *arguments], cwd=ROOT,
                                   stdout=log, stderr=log)
        try:
            deadline = time.monotonic() + 30
            while time.monotonic() < deadline:
                if process.poll() is not None:
                    log.seek(0)
                    raise RuntimeError(log.read().decode("utf-8", errors="replace"))
                try:
                    with socket.create_connection(("127.0.0.1", port), timeout=0.25):
                        break
                except OSError:
                    time.sleep(0.1)  # 仅等待服务器准备；不是正确性或性能实验。
            else:
                raise TimeoutError("server did not bind within 30 seconds")
            inspect = ["--inspect-only"] if args.inspect_only else []
            if args.workflow:
                inspect.append("--workflow")
            if args.requests:
                inspect.append("--requests")
            subprocess.run([sys.executable, args.http_check, "--base-url", f"http://127.0.0.1:{port}", *inspect],
                           cwd=ROOT, check=True, timeout=60)
            print(f"PASS owned JVM {args.jar or args.main}; startup and actual HTTP exercised")
        finally:
            if process.poll() is None:
                process.terminate()
            process.wait(timeout=10)


if __name__ == "__main__":
    main()
