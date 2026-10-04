"""Exercise a fresh loopback HTTP factory using the unchanged CLI fixtures."""
from __future__ import annotations

import argparse
import json
from pathlib import Path
from urllib.error import HTTPError
from urllib.parse import urlparse
from urllib.request import Request, urlopen

ROOT = Path(__file__).resolve().parents[1]


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--base-url", required=True)
    parser.add_argument("--token", help="Optional token for the later governed entrance")
    parser.add_argument("--inspect-only", action="store_true", help="Query a previously saved Golden world after process restart")
    arguments = parser.parse_args()
    parsed = urlparse(arguments.base_url)
    if parsed.scheme != "http" or parsed.hostname not in {"localhost", "127.0.0.1"} or parsed.path not in {"", "/"}:
        parser.error("a fresh loopback factory URL is required")
    inputs = [line for line in (ROOT / "fixtures/golden-input.txt").read_text(encoding="utf-8").splitlines()
              if line.strip() and not line.lstrip().startswith("#")]
    outputs = (ROOT / "fixtures/golden-output.txt").read_text(encoding="utf-8").splitlines()
    headers = {"Content-Type": "application/json"}
    if arguments.token:
        headers["Authorization"] = f"Bearer {arguments.token}"
    if arguments.inspect_only:
        for command, expected in (("stock WOOD-BOARD", "STOCK WOOD-BOARD 80"),
                                  ("stock SHELF", "STOCK SHELF 10"),
                                  ("purchase show P-100", "PURCHASE P-100 WOOD-BOARD 100 RECEIVED"),
                                  ("production show T-10", "PRODUCTION T-10 SHELF WOOD-BOARD 10 2 COMPLETED")):
            with urlopen(Request(arguments.base_url.rstrip("/") + "/commands",
                                 data=json.dumps({"command": command}).encode("utf-8"), headers=headers), timeout=10) as response:
                assert response.status == 200 and json.load(response)["result"] == expected
        print("PASS restarted HTTP factory retains stocks 80/10 and both completed document states")
        return
    for command, expected in zip(inputs, outputs, strict=True):
        request = Request(arguments.base_url.rstrip("/") + "/commands",
                          data=json.dumps({"command": command}).encode("utf-8"), headers=headers)
        with urlopen(request, timeout=10) as response:
            actual = json.load(response)
            assert response.status == 200 and actual["result"] == expected, (command, actual)
    for command in ("purchase receive P-100", "production complete T-10"):
        request = Request(arguments.base_url.rstrip("/") + "/commands",
                          data=json.dumps({"command": command}).encode("utf-8"), headers=headers)
        try:
            urlopen(request, timeout=10)
        except HTTPError as refusal:
            result = json.load(refusal)
            assert refusal.code == 409 and result["code"] == "STATE_CONFLICT", result
        else:
            raise AssertionError("duplicate business effect was accepted")
    for command, expected in (("stock WOOD-BOARD", "STOCK WOOD-BOARD 80"), ("stock SHELF", "STOCK SHELF 10")):
        with urlopen(Request(arguments.base_url.rstrip("/") + "/commands",
                             data=json.dumps({"command": command}).encode("utf-8"), headers=headers), timeout=10) as response:
            assert json.load(response)["result"] == expected
    print("PASS real HTTP Golden Path and duplicate refusals; final stock 80/10")


if __name__ == "__main__":
    main()
