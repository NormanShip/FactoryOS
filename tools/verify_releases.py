#!/usr/bin/env python3
"""Verify all thirteen immutable era release tags (era-00 through era-12)."""
from __future__ import annotations

from pathlib import Path
import subprocess
import sys

ROOT = Path(__file__).resolve().parents[1]

EXPECTED_RELEASES: tuple[tuple[str, str, str, str], ...] = (
    ("E00", "era-00", "49a10d8a7392968d23dba662dce22dd7f718b92c", "8dcc7ed1d909e140c86b11d935bbac9546398b18"),
    ("E01", "era-01", "520648bb9cde1644e95f38caeee6e08db5a46e6c", "d2df8e42bcf2c74dd91b51e8e69fff989818ee78"),
    ("E02", "era-02", "d2b06ab2317458b06fd09e0cb5418b18a6e92509", "d6337a796873595c0989c53845d7ac7c349fe4c4"),
    ("E03", "era-03", "a806b6c461f2e070f524533869c0fb0d44fe55d0", "001864c71417d90cfae04a91998f6b00f615cb6c"),
    ("E04", "era-04", "d4389e957b581c084cf2c7ab26abaf2f71a51d91", "3f0d2b79c4fbd882cb94a72e25cac27b424c66a4"),
    ("E05", "era-05", "7ad41681b95513158ac653b67b048b2e6a81b158", "801f46df1cf28d11ee628e9a5f4a0ce0f85c9bec"),
    ("E06", "era-06", "cae9c0ddbf289f9e2e2ca651364bdc15a31671ff", "5250a2a22115f70f542bf216371dbbc054582c27"),
    ("E07", "era-07", "7eac66ae47a33855b2605674b711c5b00ba97f76", "165a89f1d485989d315b51c39e9958b9a3a5ff5d"),
    ("E08", "era-08", "777542a5ffd5c044744fa8e4887435901d24ca1f", "ed13b6f36b59e485c9606df81f3a6f9f197a3e4b"),
    ("E09", "era-09", "44061c362d5bfb44a511b05e1f44dff1506fd757", "d5af631b127e14f7ea3b7fe16ee5ee6f8ff387c4"),
    ("E10", "era-10", "969d6f3704524cbd808d70758aed13872d6896f0", "7302d892981dad2c9400b195249a5f09512f0765"),
    ("E11", "era-11", "ef5a50d6cdbddeb23672b22d5e10ff2e32bdcde1", "bf1a82b67f5557a3e8df3545cd9b51d55eea6145"),
    ("E12", "era-12", "669ad1c180990278f02429679f98b7fc6bec7c34", "70ed5217cbf058f6917dc0a6b03757362f65a6ce"),
)


def git(reference: str) -> str:
    return subprocess.check_output(
        ["git", "rev-parse", "--verify", reference],
        cwd=ROOT,
        text=True,
        timeout=30,
    ).strip()


def main() -> int:
    try:
        for stage, tag, expected_commit, expected_tree in EXPECTED_RELEASES:
            actual_commit = git(f"refs/tags/{tag}^{{commit}}")
            actual_tree = git(f"refs/tags/{tag}^{{tree}}")
            if actual_commit != expected_commit or actual_tree != expected_tree:
                raise ValueError(
                    f"Tag {tag} drifted: expected commit={expected_commit} tree={expected_tree}, "
                    f"got commit={actual_commit} tree={actual_tree}"
                )
            print(f"PASS {stage} {tag} {actual_commit}")
        print("PASS 13 immutable era tags verified against canonical commit and tree SHAs")
        return 0
    except (subprocess.CalledProcessError, ValueError, OSError) as error:
        print(f"FAIL {error}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    sys.exit(main())
