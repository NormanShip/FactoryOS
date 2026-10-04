"""Verify the V3 classifier preserved actual E07 whitespace facts over a real HTTP history entrance."""
from __future__ import annotations

import argparse
import json
from pathlib import Path
from urllib.parse import urlparse
from urllib.request import urlopen


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--base-url", required=True)
    arguments = parser.parse_args()
    parsed = urlparse(arguments.base_url)
    assert parsed.scheme == "http" and parsed.hostname in {"localhost", "127.0.0.1"}
    root = Path(__file__).resolve().parents[1]
    commands = (root / "fixtures/history-legacy-input.txt").read_text(encoding="utf-8").splitlines()[:6]
    kinds = ["MATERIAL_ADD", "MATERIAL_ADD", "PURCHASE_CREATE", "PURCHASE_RECEIVE",
             "PRODUCTION_CREATE", "PRODUCTION_COMPLETE"]
    for kind in dict.fromkeys(kinds):
        expected = [command for command, category in zip(commands, kinds, strict=True) if category == kind]
        with urlopen(arguments.base_url.rstrip("/") + "/history?kind=" + kind + "&after=0&limit=100", timeout=10) as response:
            assert response.status == 200
            page = json.load(response)
        assert [entry["command"] for entry in page["entries"]] == expected
        assert all(entry["kind"] == kind and isinstance(entry["sequence"], str) for entry in page["entries"])
        assert page["nextAfter"] is None
    print("PASS actual V3 migration kinds and exact legacy command whitespace over HTTP; original six facts preserved")


if __name__ == "__main__":
    main()
