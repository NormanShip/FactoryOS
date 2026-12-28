#!/usr/bin/env python3
"""Verify this handoff pack and, optionally, its JDK-only reference example.

This is not a FactoryOS build, a Java parser, or a proof of teaching quality.
Only local paths are read; Java outputs go into an automatically cleaned temp dir.
"""
from __future__ import annotations

import argparse
import difflib
import json
from pathlib import Path
import re
import shutil
import subprocess
import sys
import tempfile
import textwrap
from urllib.parse import unquote, urlsplit

ROOT = Path(__file__).resolve().parents[1]
STAGE_IDS = [f"E{number:02}" for number in range(13)]
REQUIRED = [
    "README.md", "AGENTS.md", "START_HERE.md", "FactoryOS-Codex-实施任务书.md",
    "curriculum.json", "progress.json", "HANDOFF.md",
    "docs/01-SOURCE-DECISIONS.md", "docs/02-CODE-TASTE.md",
    "docs/03-TEACHING-DELIVERY.md", "docs/04-ERA-ROADMAP.md",
    "docs/05-ACCEPTANCE.md", "docs/06-EXECUTION-PLAN.md",
    "docs/07-REFERENCE-STYLE-REVIEW.md", "docs/08-REFERENCES.md",
    "templates/lesson.md", "templates/change-design.md", "templates/review.md",
    "templates/handoff.md", "templates/lesson.json", "reference-style/README.md",
    "reference-style/run.sh", "reference-style/run.ps1",
    "reference-style/expected-output.txt", "evidence/PACK-VALIDATION.md",
]


class ValidationError(Exception):
    """A declared pack contract is not satisfied."""


def contained_path(root: Path, base: Path, relative: str) -> Path:
    path = (base / unquote(relative)).resolve()
    if not path.is_relative_to(root.resolve()):
        raise ValidationError(f"Path escapes pack: {relative}")
    if not path.exists():
        raise ValidationError(f"Missing path: {path.relative_to(root.resolve())}")
    return path


def read_text(path: Path) -> str:
    try:
        content = path.read_bytes()
        text = content.decode("utf-8")
    except (OSError, UnicodeDecodeError) as error:
        raise ValidationError(f"Cannot read UTF-8 file {path}: {error}") from error
    if content.startswith(b"\xef\xbb\xbf"):
        raise ValidationError(f"UTF-8 BOM found: {path}")
    if "\r" in text:
        raise ValidationError(f"Expected LF line endings: {path}")
    return text


def prose_lines(text: str) -> list[str]:
    """Return non-fenced lines; fenced protocol examples are not active markers."""
    result: list[str] = []
    fence_character = ""
    fence_length = 0
    for line in text.splitlines():
        match = re.match(r"^\s{0,3}(`{3,}|~{3,})(.*)$", line)
        if match:
            token, remainder = match.groups()
            if not fence_character:
                fence_character, fence_length = token[0], len(token)
            elif (token[0] == fence_character and len(token) >= fence_length
                  and not remainder.strip()):
                fence_character = ""
            continue
        if not fence_character:
            result.append(line)
    if fence_character:
        raise ValidationError("Unclosed Markdown code fence")
    return result


def extract_region(source: Path, region_id: str) -> str:
    lines = read_text(source).splitlines()
    starts = [i for i, line in enumerate(lines)
              if line.strip() == f"// region {region_id}"]
    ends = [i for i, line in enumerate(lines)
            if line.strip() == f"// endregion {region_id}"]
    if len(starts) != 1 or len(ends) != 1 or starts[0] >= ends[0]:
        raise ValidationError(f"Region must exist exactly once: {source}#{region_id}")
    return textwrap.dedent("\n".join(lines[starts[0] + 1:ends[0]])).strip("\n")


SOURCE_MARKER = re.compile(r"^<!-- code: (.+?)#([A-Za-z0-9_-]+) -->$")


def source_markers(prose: list[str]) -> list[str]:
    return [line for line in prose if SOURCE_MARKER.fullmatch(line)]


def validate_snippets(root: Path, document: Path, text: str) -> int:
    prose = prose_lines(text)
    active = source_markers(prose)
    end_count = prose.count("<!-- /code -->")
    if end_count != len(active):
        raise ValidationError(f"Unpaired source block markers: {document}")
    for marker in active:
        match = SOURCE_MARKER.fullmatch(marker)
        assert match is not None
        relative, region_id = match.groups()
        source = contained_path(root, document.parent, relative)
        # Exact block shape is deliberate: small publishing convention, not all Markdown.
        block_pattern = re.escape(marker) + r"\n```java\n(.*?)\n```\n<!-- /code -->"
        blocks = re.findall(block_pattern, text, flags=re.DOTALL)
        if len(blocks) != 1:
            raise ValidationError(f"Expected one fenced Java block after {marker}")
        actual = textwrap.dedent(blocks[0]).strip("\n")
        expected = extract_region(source, region_id)
        if actual != expected:
            raise ValidationError(f"Source/document drift: {document.name} -> {relative}#{region_id}")
    return len(active)


def validate_markdown(root: Path, document: Path, *, source_root: Path | None = None) -> int:
    """Read the current edition, resolving historical assets in its source tree."""
    source_root = source_root or root
    source_document = source_root / document.relative_to(root)
    text = read_text(document)
    prose = prose_lines(text)
    if sum(line.startswith("# ") for line in prose) != 1:
        raise ValidationError(f"Expected exactly one H1: {document}")
    for target in re.findall(r"\[[^\]]+\]\(([^)]+)\)", "\n".join(prose)):
        if "{{" in target or target.startswith("#"):
            continue
        if urlsplit(target).scheme:
            continue  # External URLs are citations, not network checks.
        relative = target.split("#", 1)[0]
        if relative:
            target_path = (document.parent / unquote(relative)).resolve()
            if target_path.is_relative_to(root / "book"):
                contained_path(root, document.parent, relative)
            else:
                contained_path(source_root, source_document.parent, relative)
    return validate_snippets(source_root, source_document, text)


def load_json(path: Path) -> dict:
    try:
        value = json.loads(read_text(path))
    except json.JSONDecodeError as error:
        raise ValidationError(f"Invalid JSON in {path}: {error}") from error
    if not isinstance(value, dict):
        raise ValidationError(f"Expected JSON object: {path}")
    return value


def validate_curriculum(root: Path) -> None:
    curriculum = load_json(root / "curriculum.json")
    stages = curriculum.get("stages", [])
    if [stage.get("id") for stage in stages] != STAGE_IDS:
        raise ValidationError("Curriculum must contain ordered E00 through E12")
    for index, stage in enumerate(stages):
        expected_dependencies = [] if index == 0 else [STAGE_IDS[index - 1]]
        if stage.get("depends_on") != expected_dependencies:
            raise ValidationError(f"Invalid predecessor: {stage.get('id')}")
    progress = load_json(root / "progress.json")
    entries = progress.get("stages", [])
    if [entry.get("id") for entry in entries] != STAGE_IDS:
        raise ValidationError("Progress IDs must match curriculum")
    allowed = {"not_started", "in_progress", "blocked", "verified"}
    for entry in entries:
        if entry.get("status") not in allowed:
            raise ValidationError(f"Unknown status: {entry}")
        if entry["status"] == "verified":
            if not entry.get("code_ref") or not entry.get("evidence"):
                raise ValidationError(f"Verified stage lacks code reference/evidence: {entry['id']}")
            for relative in entry["evidence"]:
                contained_path(root, root, relative)
    # This checks evidence presence only. Human review must resolve Git refs and inspect evidence.
    roadmap = read_text(root / "docs/04-ERA-ROADMAP.md")
    for stage_id in STAGE_IDS:
        if not re.search(r"^## " + re.escape(stage_id) + r"\b", roadmap, re.MULTILINE):
            raise ValidationError(f"Roadmap missing heading: {stage_id}")


def validate_pack(root: Path) -> tuple[int, int]:
    for relative in REQUIRED:
        if not (root / relative).is_file():
            raise ValidationError(f"Required file missing: {relative}")
    # Limit to the handoff's owned documents, not all future FactoryOS source documents.
    documents = sorted(root.glob("*.md"))
    for directory in ("docs", "templates", "reference-style", "evidence"):
        documents.extend(sorted((root / directory).glob("*.md")))
    snippets = sum(validate_markdown(root, document) for document in documents)
    validate_curriculum(root)
    for path in (root / "reference-style").rglob("*.java"):
        text = read_text(path)
        if "\t" in text:
            raise ValidationError(f"Java tab indentation: {path}")
    return len(documents), snippets


def run_checked(command: list[str], cwd: Path) -> subprocess.CompletedProcess[str]:
    result = subprocess.run(command, cwd=cwd, text=True, encoding="utf-8",
                            capture_output=True, timeout=45, check=False)
    if result.returncode != 0:
        raise ValidationError(
            f"Command failed ({result.returncode}): {' '.join(command)}\n"
            + result.stdout + result.stderr)
    return result


def run_java(root: Path) -> None:
    javac, java = shutil.which("javac"), shutil.which("java")
    if not javac or not java:
        raise ValidationError("--run-java requires an installed JDK 21 or newer")
    reference = root / "reference-style"
    sources = sorted((reference / "src").rglob("*.java"))
    sources += sorted((reference / "test").rglob("*.java"))
    if not sources:
        raise ValidationError("Reference Java sources are missing")
    with tempfile.TemporaryDirectory(prefix="factoryos-style-") as temp:
        classes = Path(temp) / "classes"
        classes.mkdir()
        run_checked([javac, "--release", "21", "-encoding", "UTF-8", "-Xlint:all",
                     "-Werror", "-d", str(classes), *map(str, sources)], root)
        tests = run_checked([java, "-cp", str(classes), "factoryos.example.InventoryTest"], root)
        print(tests.stdout, end="")
        demo = run_checked([java, "-cp", str(classes), "factoryos.example.InventoryDemo"], root)
        expected = read_text(reference / "expected-output.txt")
        if demo.stdout != expected:
            difference = "".join(difflib.unified_diff(
                expected.splitlines(True), demo.stdout.splitlines(True),
                fromfile="expected-output.txt", tofile="actual output"))
            raise ValidationError("Golden output mismatch\n" + difference)
        print(demo.stdout, end="")
        print("PASS golden output")


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--run-java", action="store_true", help="Compile and run the reference example")
    args = parser.parse_args()
    try:
        documents, snippets = validate_pack(ROOT)
        print(f"PASS {documents} Markdown files; {snippets} source blocks; 13 stage definitions")
        if args.run_java:
            run_java(ROOT)
        else:
            print("NOT_RUN Java reference example (use --run-java)")
        print("SCOPE: handoff pack and reference example, not full FactoryOS implementation")
        return 0
    except (ValidationError, OSError, subprocess.TimeoutExpired) as error:
        print(f"FAIL {error}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    sys.exit(main())
