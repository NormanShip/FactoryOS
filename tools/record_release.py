"""Record already-created immutable tags and real successful stage evidence."""
from __future__ import annotations

import argparse
from datetime import datetime, timezone
import json
from pathlib import Path
import subprocess

ROOT = Path(__file__).resolve().parents[1]


def git(*arguments: str) -> str:
    return subprocess.check_output(["git", *arguments], cwd=ROOT, text=True).strip()


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--stage", required=True, choices=[f"E{i:02}" for i in range(13)])
    parser.add_argument("--checks", nargs="+", required=True)
    arguments = parser.parse_args()
    for evidence in arguments.checks:
        metadata = json.loads((ROOT / evidence).read_text(encoding="utf-8"))
        if metadata.get("result") != "PASS" or metadata.get("exit_code") != 0:
            raise ValueError(f"Check did not pass: {evidence}")
    number = int(arguments.stage[1:])
    tag = f"era-{number:02}"
    commit = git("rev-parse", "--verify", f"refs/tags/{tag}^{{commit}}")
    manifest_path = ROOT / "reports/GIT-RELEASES.json"
    manifest = json.loads(manifest_path.read_text(encoding="utf-8"))
    if any(item["stage"] == arguments.stage for item in manifest["stages"]):
        raise ValueError("Stage already recorded; immutable records must not be replaced")
    manifest["recorded_utc"] = datetime.now(timezone.utc).isoformat()
    manifest["stages"].append({
        "stage": arguments.stage, "tag": tag, "commit": commit,
        "tree": git("rev-parse", f"{tag}^{{tree}}"),
        "commit_date": git("show", "-s", "--format=%cI", tag),
        "clean_release_evidence": next(item for item in arguments.checks if "clean" in item),
        "checks": arguments.checks,
    })
    manifest_path.write_text(json.dumps(manifest, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    progress_path = ROOT / "progress.json"
    progress = json.loads(progress_path.read_text(encoding="utf-8"))
    stage = next(item for item in progress["stages"] if item["id"] == arguments.stage)
    stage.update(status="verified", code_ref=tag, verified_commit=commit,
                 evidence=arguments.checks + [f"reports/{arguments.stage}-VERIFICATION.md"])
    progress["next_stage"] = f"E{number + 1:02}" if number < 12 else None
    progress_path.write_text(json.dumps(progress, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(f"RECORDED {arguments.stage} {tag} {commit}")


if __name__ == "__main__":
    main()
