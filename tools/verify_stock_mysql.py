"""Run stock, journal and reliability checks against a fresh loopback MySQL 8.4 container."""
from __future__ import annotations

import argparse
import os
from pathlib import Path
import secrets
import subprocess
import time

ROOT = Path(__file__).resolve().parents[1]
IMAGE = "mysql@sha256:40cbe63f35f4ebcf8261d4bf3eceabce8a7d0043fef38b36315206a0c91a60ea"
SCHEMA = "factoryos_teaching_test"
USER = "factorylab"
SUITES = "JdbcRequestServiceIT,GovernedRequestServiceIT,JdbcHistoryQueryIT,StoreContractIT,OutboxContractIT"


def wait_for_mysql(container: str) -> None:
    # During initialization MySQL briefly accepts socket-only connections. Check TCP with the test user.
    deadline = time.monotonic() + 120
    while time.monotonic() < deadline:
        probe = subprocess.run([
            "docker", "exec", container, "sh", "-c",
            'MYSQL_PWD="$MYSQL_PASSWORD" mysql --ssl-mode=REQUIRED -h127.0.0.1 '
            '-u"$MYSQL_USER" "$MYSQL_DATABASE" -Nse "SELECT 1"',
        ], capture_output=True, text=True, timeout=10)
        if probe.returncode == 0 and probe.stdout.strip() == "1":
            return
        time.sleep(1)
    raise RuntimeError("MySQL did not accept a TLS query within 120 seconds")


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--workshop", action="store_true", help="also check authenticated workbench HTTP reads")
    args = parser.parse_args()
    suites = SUITES + (",GovernedHttpIT" if args.workshop else "")
    # No host database, existing application account or persistent volume is used.
    password = secrets.token_hex(24)
    container = subprocess.check_output([
        "docker", "run", "--detach", "--rm", "--tmpfs", "/var/lib/mysql:rw,size=1g",
        "-p", "127.0.0.1::3306", "-e", "MYSQL_ROOT_PASSWORD", "-e", "MYSQL_PASSWORD",
        "-e", f"MYSQL_DATABASE={SCHEMA}", "-e", f"MYSQL_USER={USER}",
        IMAGE, "--log-bin-trust-function-creators=ON",
    ], env=dict(os.environ, MYSQL_ROOT_PASSWORD=secrets.token_hex(24), MYSQL_PASSWORD=password),
       text=True).strip()
    try:
        wait_for_mysql(container)
        address = subprocess.check_output(["docker", "port", container, "3306/tcp"], text=True).strip()
        host, _, port = address.partition(":")
        if host != "127.0.0.1" or not port.isdecimal():
            raise RuntimeError("expected exactly one loopback MySQL port")
        env = {k: v for k, v in os.environ.items() if not k.startswith("FACTORYOS_")}
        env.update(FACTORYOS_TEST_JDBC_URL=f"jdbc:mysql://{address}/{SCHEMA}?sslMode=REQUIRED",
                   FACTORYOS_JDBC_USER=USER, FACTORYOS_JDBC_PASSWORD=password)
        if args.workshop:
            for role in ("VIEWER", "OPERATOR", "MANAGER"):
                env[f"FACTORYOS_{role}_TOKEN"] = secrets.token_urlsafe(32)
        wrapper = ["mvnw.cmd"] if os.name == "nt" else ["bash", "mvnw"]
        subprocess.run([*wrapper, "-B", "-ntp", "-Pmysql", f"-Dit.test={suites}", "verify"],
                       cwd=ROOT, env=env, check=True)
    finally:
        subprocess.run(["docker", "stop", container], check=True, stdout=subprocess.DEVNULL)


if __name__ == "__main__":
    main()
