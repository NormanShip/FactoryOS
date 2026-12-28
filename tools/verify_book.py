#!/usr/bin/env python3
"""Check lesson references against their real release tags, or an explicit pending stage.

This is a small publishing check, not a Java parser or a business test runner.
Historical lessons are read with their historical sources: today's refactoring
must not make an accurate earlier chapter appear to have source drift.
"""
from __future__ import annotations

import argparse
from dataclasses import dataclass
import io
from pathlib import Path
import re
import subprocess
import sys
import tempfile
import tarfile

from verify_pack import (
    ValidationError, contained_path, extract_region, load_json, prose_lines,
    read_text, source_markers, validate_markdown,
)

ROOT = Path(__file__).resolve().parents[1]
STAGES = {f"E{number:02}" for number in range(13)}


@dataclass(frozen=True)
class BookValidation:
    lessons: int
    documents: int
    source_blocks: int
    references: tuple[str, ...]


def git_bytes(root: Path, *arguments: str) -> bytes:
    result = subprocess.run(
        ["git", *arguments], cwd=root, capture_output=True, timeout=30,
        check=False,
    )
    if result.returncode != 0:
        reason = result.stderr.decode("utf-8", errors="replace").strip()
        raise ValidationError(f"Git reference check failed: {reason}")
    return result.stdout


def release_snapshot(root: Path, code_ref: str, destination: Path) -> str:
    """Resolve an actual tag and materialize its blobs without touching the checkout."""
    if not code_ref or code_ref.startswith("-") or any(char.isspace() for char in code_ref):
        raise ValidationError(f"Invalid release tag: {code_ref!r}")
    commit = git_bytes(
        root, "rev-parse", "--verify", f"refs/tags/{code_ref}^{{commit}}",
    ).decode("ascii").strip()
    # 一个Git归档保留真实blob；逐文件启动git show在13个阶段时成本显著。
    archive = git_bytes(root, "-c", "core.autocrlf=false", "archive", "--format=tar", commit)
    with tarfile.open(fileobj=io.BytesIO(archive)) as files:
        for member in files.getmembers():
            target = (destination / member.name).resolve()
            if not target.is_relative_to(destination.resolve()):
                raise ValidationError(f"Git path escapes snapshot: {member.name}")
            if not (member.isfile() or member.isdir()):
                raise ValidationError(f"Unsupported Git entry in lesson snapshot: {member.name}")
        files.extractall(destination, filter="data")
    return commit


def required_text(value: object, field: str) -> str:
    if not isinstance(value, str) or not value.strip():
        raise ValidationError(f"Lesson field must be a nonempty string: {field}")
    return value


def required_strings(value: object, field: str) -> list[str]:
    if not isinstance(value, list) or not value:
        raise ValidationError(f"Lesson field must be a nonempty list: {field}")
    return [required_text(item, field) for item in value]


def lesson_path(root: Path, reference: str) -> Path:
    """References are root-relative files, optionally followed by a Java method or region."""
    relative, separator, symbol = reference.partition("#")
    path = contained_path(root, root, relative)
    if not path.is_file():
        raise ValidationError(f"Lesson reference must name a file: {reference}")
    if not separator:
        return path
    if not re.fullmatch(r"[A-Za-z_$][A-Za-z0-9_$-]*", symbol):
        raise ValidationError(f"Invalid lesson symbol: {reference}")
    text = read_text(path)
    if any(line.strip() == f"// region {symbol}" for line in text.splitlines()):
        extract_region(path, symbol)
        return path
    # JUnit permits package-visible tests. Require a return type and body so
    # a same-named invocation (including `return method();`) is not a declaration.
    declarations = re.sub(r"/\*.*?\*/|//[^\n]*", "", text, flags=re.DOTALL)
    method = (r"^\s*(?:(?:public|protected|private|static|final|synchronized|"
              r"abstract|native|strictfp|default)\s+)*"
              r"(?!return\b|throw\b|new\b|yield\b)"
              r"(?:[\w$<>\[\],.?]+\s+)+" + re.escape(symbol)
              + r"\s*\([^;{}]*\)\s*(?:throws\s+[\w$.,\s]+)?\s*\{")
    if path.suffix != ".java" or not re.search(method, declarations, re.MULTILINE):
        raise ValidationError(f"Missing Java method or region: {reference}")
    return path


def validate_lesson(root: Path, lesson_file: Path, snapshot: Path) -> tuple[int, int]:
    lesson = load_json(lesson_file)
    lesson_path(snapshot, required_text(lesson.get("entrypoint"), "entrypoint"))
    for reference in required_strings(lesson.get("reading_order"), "reading_order"):
        lesson_path(snapshot, reference)
    required_strings(lesson.get("commands"), "commands")
    for field in ("golden_input", "golden_output"):
        lesson_path(snapshot, required_text(lesson.get(field), field))
    for field in ("change_design", "review"):
        lesson_path(root, required_text(lesson.get(field), field))
    for reference in required_strings(lesson.get("evidence"), "evidence"):
        lesson_path(snapshot, reference)
    regions = lesson.get("source_regions", [])
    if not isinstance(regions, list):
        raise ValidationError("Lesson source_regions must be a list")
    for region in regions:
        if not isinstance(region, dict):
            raise ValidationError("Lesson source region must be an object")
        path = required_text(region.get("path"), "source_regions.path")
        name = required_text(region.get("region"), "source_regions.region")
        source = lesson_path(snapshot, path)
        extract_region(source, name)
    if not (lesson_file.parent / "README.md").is_file():
        raise ValidationError(f"Lesson reading entry missing: {lesson_file.parent / 'README.md'}")
    documents = sorted(lesson_file.parent.rglob("*.md"))
    # Keep every published excerpt under verification, even if an editor removes
    # both markers. New explanations, examples and links belong to today's book.
    if snapshot != root:
        published = snapshot / lesson_file.parent.relative_to(root)
        for original in published.rglob("*.md"):
            current = contained_path(root, root, original.relative_to(snapshot).as_posix())
            required = set(source_markers(prose_lines(read_text(original))))
            missing = required.difference(source_markers(prose_lines(read_text(current))))
            if missing:
                raise ValidationError(f"Missing published excerpt in {current}: {sorted(missing)}")
    return len(documents), sum(
        validate_markdown(root, document, source_root=snapshot) for document in documents
    )


def validate_book(root: Path, pending: set[str] | None = None) -> BookValidation:
    root = root.resolve()
    pending = set() if pending is None else pending
    if not pending <= STAGES:
        raise ValidationError(f"Unknown pending stages: {sorted(pending - STAGES)}")
    lesson_files = sorted((root / "book").rglob("lesson.json"))
    if not lesson_files:
        raise ValidationError("No implemented lesson.json under book/")
    # Standalone pages have no era. Chapters are checked with their own tag below.
    chapters = {lesson.parent for lesson in lesson_files}
    for document in sorted((root / "book").rglob("*.md")):
        if ".vitepress" in document.parts or chapters.intersection(document.parents):
            continue
        validate_markdown(root, document)
    documents = source_blocks = 0
    references: list[str] = []
    seen_stages: set[str] = set()
    with tempfile.TemporaryDirectory(prefix="factoryos-book-") as temp:
        for lesson_file in lesson_files:
            current = load_json(lesson_file)
            stage = required_text(current.get("stage"), "stage")
            if stage not in STAGES:
                raise ValidationError(f"Unknown lesson stage: {stage}")
            if stage in seen_stages:
                raise ValidationError(f"Duplicate lesson stage: {stage}")
            seen_stages.add(stage)
            code_ref = required_text(current.get("code_ref"), "code_ref")
            if stage in pending:
                snapshot_root = root
                references.append(f"{stage}: PENDING worktree ({code_ref})")
            else:
                if code_ref != f"era-{stage[1:]}":
                    raise ValidationError(f"Unexpected release tag for {stage}: {code_ref}")
                snapshot_root = Path(temp) / stage
                snapshot_root.mkdir()
                commit = release_snapshot(root, code_ref, snapshot_root)
                references.append(f"{stage}: TAG {code_ref} {commit}")
            snapshot_lesson = contained_path(
                snapshot_root, snapshot_root, lesson_file.relative_to(root).as_posix(),
            )
            frozen = load_json(snapshot_lesson)
            if frozen.get("stage") != stage or frozen.get("code_ref") != code_ref:
                raise ValidationError(f"Lesson/tag identity mismatch: {lesson_file}")
            lesson_documents, lesson_blocks = validate_lesson(root, lesson_file, snapshot_root)
            documents += lesson_documents
            source_blocks += lesson_blocks
    if pending - seen_stages:
        raise ValidationError(f"Pending stage has no lesson: {sorted(pending - seen_stages)}")
    return BookValidation(len(lesson_files), documents, source_blocks, tuple(references))


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--pending", action="append", default=[], metavar="E00",
                        help="Check an untagged stage in the worktree (repeatable)")
    arguments = parser.parse_args()
    try:
        result = validate_book(ROOT, set(arguments.pending))
        if result.lessons != len(STAGES):
            raise ValidationError(f"Expected {len(STAGES)} lessons, found {result.lessons}")
        for reference in result.references:
            print(reference)
        print(f"PASS {result.lessons} lessons; {result.documents} current chapter Markdown files; "
              f"{result.source_blocks} source blocks")
        print("SCOPE: publication references and excerpts; business checks run separately")
        return 0
    except (ValidationError, OSError, UnicodeError, subprocess.TimeoutExpired) as error:
        print(f"FAIL {error}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    sys.exit(main())
