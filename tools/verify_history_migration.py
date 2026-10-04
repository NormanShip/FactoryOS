"""Seed through the already compiled E07 CLI, then verify real V3 upgrade through the new CLI."""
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
    parser.add_argument("--seed", action="store_true", help="Run before recompiling E08; requires an empty owned test factory")
    arguments = parser.parse_args()
    url = os.environ.get("FACTORYOS_TEST_JDBC_URL", "")
    if not re.fullmatch(r"jdbc:mysql://(?:127\.0\.0\.1|localhost):[0-9]{1,5}/factoryos_teaching_test(?:\?[^\r\n]*)?", url):
        parser.error("only the explicit teaching test database is allowed")
    environment = dict(os.environ, FACTORYOS_JDBC_URL=url)
    if arguments.seed:
        classes = ROOT / "target/classes"
        if not (classes / "db/migration/V2__request_result.sql").exists() or (classes / "db/migration/V3__command_kind.class").exists():
            parser.error("seed requires the E07 compiled artifact with V2 and without V3; use an era-07 checkout")
    class_file = ROOT / "target/classes/factoryos/FactoryOS.class"
    print("actual FactoryOS.class SHA256 " + hashlib.sha256(class_file.read_bytes()).hexdigest())
    classpath = str(ROOT / "target/classes") + os.pathsep + (ROOT / "target/classpath.txt").read_text().strip()
    if arguments.seed:
        inputs = (ROOT / "fixtures/history-legacy-input.txt").read_text(encoding="utf-8")
        expected = (ROOT / "fixtures/history-legacy-output.txt").read_text(encoding="utf-8")
    else:
        inputs = "stock LEGACY-WOOD\nstock LEGACY-SHELF\npurchase show LEGACY-P-100\nproduction show LEGACY-T-10\n"
        expected = ("STOCK LEGACY-WOOD 80\nSTOCK LEGACY-SHELF 10\n"
                    "PURCHASE LEGACY-P-100 LEGACY-WOOD 100 RECEIVED\n"
                    "PRODUCTION LEGACY-T-10 LEGACY-SHELF LEGACY-WOOD 10 2 COMPLETED\n")
    actual = subprocess.run(["java", "-Dfile.encoding=UTF-8", "-cp", classpath,
                             "factoryos.FactoryOS", "--mysql"], cwd=ROOT, env=environment,
                            input=inputs, text=True, encoding="utf-8", capture_output=True, timeout=30)
    print(actual.stdout, end="")
    print(actual.stderr, end="")
    assert actual.returncode == 0 and actual.stdout == expected, "legacy migration facts differed"
    print("PASS " + ("legacy whitespace commands seeded through the compiled E07 CLI"
                     if arguments.seed else "new compiled CLI migrated and restored all legacy facts"))


if __name__ == "__main__":
    main()
