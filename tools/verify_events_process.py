"""Exercise completion delivery using distinct real CLI JVMs on the owned test database."""
from __future__ import annotations

import argparse
import hashlib
import os
from pathlib import Path
import re
import subprocess

ROOT = Path(__file__).resolve().parents[1]


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--seed", action="store_true", help="Requires an empty test factory; creates only synthetic facts")
    arguments = parser.parse_args()
    url = os.environ.get("FACTORYOS_TEST_JDBC_URL", "")
    if not re.fullmatch(r"jdbc:mysql://(?:127\.0\.0\.1|localhost):[0-9]{1,5}/factoryos_teaching_test(?:\?[^\r\n]*)?", url):
        parser.error("only the explicit teaching test database is allowed")
    environment = dict(os.environ, FACTORYOS_JDBC_URL=url)
    classpath = str(ROOT / "target/classes") + os.pathsep + (ROOT / "target/classpath.txt").read_text().strip()
    print("actual FactoryOS.class SHA256 " + hashlib.sha256(
        (ROOT / "target/classes/factoryos/FactoryOS.class").read_bytes()).hexdigest())

    def run(args: list[str], inputs: str, expected: str) -> None:
        result = subprocess.run(["java", "-Dfile.encoding=UTF-8", "-cp", classpath,
                                 "factoryos.FactoryOS", *args], cwd=ROOT, env=environment,
                                input=inputs, text=True, encoding="utf-8", capture_output=True, timeout=30)
        print(result.stdout, end="")
        if result.returncode != 0 or result.stdout != expected:
            print(result.stderr, end="")
            raise AssertionError(f"actual exit/output differed for {args}: exit={result.returncode}")

    if arguments.seed:
        run(["--requests-mysql"], (ROOT / "fixtures/requests-input.txt").read_text(encoding="utf-8"),
            (ROOT / "fixtures/requests-output.txt").read_text(encoding="utf-8"))
    run(["--dispatch-outbox", "100"], "", "DISPATCH loaded=1 recorded=1 duplicates=0 acknowledged=1\n")
    run(["--dispatch-outbox", "100"], "", "DISPATCH loaded=0 recorded=0 duplicates=0 acknowledged=0\n")
    run(["--requests-mysql"], "request R-T-COMPLETE production complete T-10\nstock WOOD-BOARD\nstock SHELF\n",
        "OK production T-10 COMPLETED\nSTOCK WOOD-BOARD 80\nSTOCK SHELF 10\n")
    run(["--dispatch-outbox", "100"], "", "DISPATCH loaded=0 recorded=0 duplicates=0 acknowledged=0\n")
    print("PASS independent JVM delivery, restart, same-key completion and unchanged 80/10 facts")


if __name__ == "__main__":
    main()
