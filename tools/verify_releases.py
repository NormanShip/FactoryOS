"""Resolve all thirteen real era tags and check their recorded acceptance evidence."""
from __future__ import annotations

import json
from pathlib import Path
import subprocess

ROOT = Path(__file__).resolve().parents[1]


def git(reference: str) -> str:
    return subprocess.check_output(["git", "rev-parse", "--verify", reference],
                                   cwd=ROOT, text=True, timeout=30).strip()


def main() -> None:
    manifest = json.loads((ROOT / "reports/GIT-RELEASES.json").read_text(encoding="utf-8"))
    progress = json.loads((ROOT / "progress.json").read_text(encoding="utf-8"))
    expected = [f"E{number:02}" for number in range(13)]
    if [stage["stage"] for stage in manifest["stages"]] != expected:
        raise ValueError("manifest must contain each E00..E12 exactly once, in order")
    if [stage["id"] for stage in progress["stages"]] != expected or progress["next_stage"] is not None:
        raise ValueError("progress must contain all stages and no invented next era")
    for release, stage in zip(manifest["stages"], progress["stages"], strict=True):
        tag = f"era-{release['stage'][1:]}"
        commit = git(f"refs/tags/{tag}^{{commit}}")
        if (release["tag"] != tag or release["commit"] != commit
                or release["tree"] != git(f"refs/tags/{tag}^{{tree}}")
                or stage["status"] != "verified" or stage["code_ref"] != tag
                or stage["verified_commit"] != commit):
            raise ValueError(f"actual Git identity or acceptance differs: {tag}")
        # E00..E02早于record_release，原清单只记录clean；保留原格式和真实历史。
        checks = release.get("checks")
        if checks is None and release["stage"] in {"E00", "E01", "E02"}:
            checks = [release["clean_release_evidence"]]
        if not isinstance(checks, list) or release["clean_release_evidence"] not in checks:
            raise ValueError(f"missing clean release evidence: {tag}")
        for reference in checks:
            path = (ROOT / reference).resolve()
            if not path.is_relative_to(ROOT) or not path.is_file():
                raise ValueError(f"missing local check: {reference}")
            check = json.loads(path.read_text(encoding="utf-8"))
            if check.get("result") != "PASS" or check.get("exit_code") != 0:
                raise ValueError(f"recorded check did not actually pass: {reference}")
        print(f"PASS {release['stage']} {tag} {commit}")
    print("PASS 13 actual immutable tag identities, verified progress and successful clean evidence")
    print("SCOPE: recorded identity/evidence consistency; execution and human reading are separate gates")


if __name__ == "__main__":
    main()
