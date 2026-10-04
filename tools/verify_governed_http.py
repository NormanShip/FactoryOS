"""Use real loopback HTTP to prove actor permissions and the controlled 80/10 path."""
from __future__ import annotations

import argparse
from contextlib import closing
import http.client
import json
import os
from pathlib import Path
from urllib.parse import urlsplit

ROOT = Path(__file__).resolve().parents[1]


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--base-url", required=True)
    parser.add_argument("--inspect-only", action="store_true")
    arguments = parser.parse_args()
    address = urlsplit(arguments.base_url)
    if address.scheme != "http" or address.hostname != "127.0.0.1" or not address.port:
        parser.error("an explicit loopback HTTP port is required")
    tokens = {role: os.environ.get(f"FACTORYOS_{role.upper()}_TOKEN", "")
              for role in ("viewer", "operator", "manager")}
    if any(not value for value in tokens.values()):
        parser.error("three explicit token environment variables are required")

    def send(method: str, path: str, role: str | None, body: dict[str, str] | None,
             status: int, result: str | None = None, key: str | None = None,
             duplicate: bool = False) -> dict[str, object]:
        payload = json.dumps(body).encode() if body is not None else b""
        with closing(http.client.HTTPConnection(address.hostname, address.port, timeout=10)) as connection:
            connection.putrequest(method, path)
            connection.putheader("Content-Type", "application/json; charset=UTF-8")
            connection.putheader("Content-Length", str(len(payload)))
            if role:
                token = tokens[role] if role in tokens else "x" * 43
                connection.putheader("Authorization", "Bearer " + token)
                if duplicate:
                    connection.putheader("Authorization", "Bearer " + token)
            if key:
                connection.putheader("Idempotency-Key", key)
            connection.endheaders(payload)
            response = connection.getresponse()
            value = json.loads(response.read())
            assert response.status == status, f"expected {status}, actual {response.status}: {value}"
            if result is not None:
                assert value["result"] == result, value
            if status in (401, 403):
                assert value["code"] == ("UNAUTHENTICATED" if status == 401 else "FORBIDDEN"), value
            return value

    if not arguments.inspect_only:
        command = {"command": "material add WOOD-BOARD RAW"}
        send("POST", "/commands", None, command, 401)
        send("POST", "/commands", "wrong", command, 401)
        send("POST", "/commands", "operator", command, 401, duplicate=True)
        send("POST", "/commands", "viewer", command, 403, key="DENIED-WOOD")
        send("POST", "/commands", "operator", {"command": "stock WOOD-BOARD", "actor": "manager"}, 400)
        send("POST", "/commands", "operator", {"command": "purchase approve P-100"}, 403, key="R-P-APPROVE")
        send("POST", "/commands", "operator", {"command": "purchase create BYPASS WOOD-BOARD 1"}, 403)
        actual_inputs = (ROOT / "fixtures/requests-input.txt").read_text(encoding="utf-8").splitlines()
        outputs = (ROOT / "fixtures/requests-output.txt").read_text(encoding="utf-8").splitlines()
        for line, expected in zip(actual_inputs, outputs, strict=True):
            words = line.split(maxsplit=2)
            key, text = (words[1], words[2]) if words[0] == "request" else (None, line)
            role = "manager" if " approve " in text else "operator"
            send("POST", "/commands", role, {"command": text}, 200, expected, key)
        send("POST", "/commands", "manager", command, 403, key="R-WOOD")
        send("POST", "/commands", "operator", {"command": "production complete T-10"},
             200, "OK production T-10 COMPLETED", key="R-T-COMPLETE")
    send("GET", "/history?kind=PRODUCTION_COMPLETE", None, None, 401)
    send("OPTIONS", "/history", None, None, 401)
    page = send("GET", "/history?kind=PRODUCTION_COMPLETE", "viewer", None, 200)
    assert len(page["entries"]) == 1 and page["entries"][0]["command"] == "production complete T-10", page
    for text, expected in (("stock WOOD-BOARD", "STOCK WOOD-BOARD 80"), ("stock SHELF", "STOCK SHELF 10")):
        send("POST", "/commands", "viewer", {"command": text}, 200, expected)
    print("PASS actual governed HTTP actor permissions, protected history, controlled facts 80/10" +
          (" after restart" if arguments.inspect_only else ", same-key replay and cross-actor refusal"))


if __name__ == "__main__":
    main()
