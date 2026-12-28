"""Real temporary Git histories prove publication checks use the declared era."""
from __future__ import annotations

import json
from pathlib import Path
import subprocess
import tempfile
import unittest

from verify_book import ValidationError, lesson_path, validate_book


class EraPublishingTest(unittest.TestCase):
    def setUp(self) -> None:
        self.temp = tempfile.TemporaryDirectory(prefix="factoryos-book-test-")
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)
        self.lesson_directory = "book/01-system/E00-cli"
        self.git("init", "--quiet")
        self.write_source(1)
        self.write(f"{self.lesson_directory}/README.md",
                   "# E00\n\n[Input](../../../fixtures/input.txt)\n\n"
                   "<!-- code: ../../../src/Main.java#behavior -->\n"
                   "```java\npublic static int main() { return 1; }\n"
                   "```\n<!-- /code -->\n")
        self.write(f"{self.lesson_directory}/CHANGE-DESIGN.md", "# Change Design\n")
        self.write(f"{self.lesson_directory}/REVIEW.md", "# Review\n")
        self.write("fixtures/input.txt", "stock WOOD\n")
        self.write("fixtures/output.txt", "0\n")
        self.write("reports/E00.md", "# Evidence\nActually checked in this test fixture.\n")
        self.lesson = {
            "stage": "E00", "code_ref": "era-00",
            "entrypoint": "src/Main.java#main",
            "reading_order": ["src/Main.java#main", "fixtures/input.txt"],
            "commands": ["java Main"],
            "golden_input": "fixtures/input.txt", "golden_output": "fixtures/output.txt",
            "change_design": f"{self.lesson_directory}/CHANGE-DESIGN.md",
            "review": f"{self.lesson_directory}/REVIEW.md",
            "evidence": ["reports/E00.md"],
            "source_regions": [{"path": "src/Main.java", "region": "behavior"}],
        }
        self.write_lesson()

    def git(self, *arguments: str) -> None:
        result = subprocess.run(
            ["git", *arguments], cwd=self.root, capture_output=True,
            text=True, encoding="utf-8", check=False,
        )
        self.assertEqual(0, result.returncode, result.stderr)

    def write(self, name: str, text: str) -> None:
        path = self.root / name
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(text, encoding="utf-8", newline="\n")

    def write_source(self, value: int) -> None:
        self.write("src/Main.java", "public final class Main {\n"
                   "    // region behavior\n"
                   f"    public static int main() {{ return {value}; }}\n"
                   "    // endregion behavior\n}\n")

    def write_lesson(self) -> None:
        self.write(f"{self.lesson_directory}/lesson.json",
                   json.dumps(self.lesson, ensure_ascii=False, indent=2) + "\n")

    def test_method_name_is_not_a_prefix_match_of_a_region(self) -> None:
        self.write("src/Task.java", "public final class Task {\n"
                   "    public static Task controlled() { return new Task(); }\n"
                   "    // region controlled-production\n"
                   "    public void issue() {}\n"
                   "    // endregion controlled-production\n}\n")
        self.assertEqual(self.root / "src/Task.java",
                         lesson_path(self.root, "src/Task.java#controlled"))

    def publish(self) -> None:
        self.git("add", ".")
        self.git("-c", "user.name=Publishing Test", "-c",
                 "user.email=publishing-test@example.invalid", "commit", "--quiet", "-m", "E00")
        self.git("tag", "era-00")

    def test_historical_lesson_survives_current_source_and_fixture_changes(self) -> None:
        self.publish()
        self.write_source(2)
        (self.root / "fixtures/input.txt").unlink()
        result = validate_book(self.root)
        self.assertEqual(1, result.lessons)
        self.assertEqual(1, result.source_blocks)
        self.assertIn("TAG era-00", result.references[0])
        with self.assertRaisesRegex(ValidationError, "Missing path"):
            validate_book(self.root, {"E00"})

    def test_pending_source_drift_is_rejected(self) -> None:
        self.publish()
        self.write_source(2)
        with self.assertRaisesRegex(ValidationError, "Source/document drift"):
            validate_book(self.root, {"E00"})

    def edit_chapter(self, original: str, replacement: str) -> None:
        name = f"{self.lesson_directory}/README.md"
        text = (self.root / name).read_text(encoding="utf-8")
        self.assertIn(original, text)
        self.write(name, text.replace(original, replacement))

    def test_current_excerpt_must_match_the_tag_even_if_it_matches_main(self) -> None:
        self.publish()
        self.write_source(2)
        self.edit_chapter("return 1;", "return 2;")
        with self.assertRaisesRegex(ValidationError, "Source/document drift"):
            validate_book(self.root)

    def test_removing_both_markers_cannot_silently_drop_a_published_excerpt(self) -> None:
        self.publish()
        self.edit_chapter("<!-- code: ../../../src/Main.java#behavior -->", "")
        self.edit_chapter("<!-- /code -->", "")
        with self.assertRaisesRegex(ValidationError, "Missing published excerpt"):
            validate_book(self.root)

    def test_current_lesson_metadata_is_checked_against_the_tag(self) -> None:
        self.publish()
        self.lesson["reading_order"] = ["src/Main.java#noSuchMethod"]
        self.write_lesson()
        with self.assertRaisesRegex(ValidationError, "Missing Java method or region"):
            validate_book(self.root)

    def test_book_links_use_current_edition_and_fixture_links_use_tag(self) -> None:
        self.publish()
        (self.root / "fixtures/input.txt").unlink()
        self.write("book/appendix.md", "# New appendix\n")
        self.edit_chapter("# E00", "# E00\n\n[Appendix](../../appendix.md)")
        self.assertEqual(1, validate_book(self.root).source_blocks)
        (self.root / "book/appendix.md").unlink()
        with self.assertRaisesRegex(ValidationError, "Missing path"):
            validate_book(self.root)

    def test_deleted_chapter_document_is_not_supplied_by_the_tag(self) -> None:
        self.publish()
        (self.root / self.lesson_directory / "REVIEW.md").unlink()
        with self.assertRaisesRegex(ValidationError, "Missing path"):
            validate_book(self.root)

    def test_standalone_guide_rejects_missing_chapter_link(self) -> None:
        self.publish()
        self.write("book/guide.md", "# Guide\n\n[Lost](missing/README.md)\n")
        with self.assertRaisesRegex(ValidationError, "Missing path"):
            validate_book(self.root)

    def test_repeated_stage_is_rejected(self) -> None:
        self.publish()
        self.write("book/duplicate/lesson.json", json.dumps(self.lesson))
        with self.assertRaisesRegex(ValidationError, "Duplicate lesson stage"):
            validate_book(self.root)

    def test_alternate_tag_cannot_replace_the_canonical_release(self) -> None:
        self.lesson["code_ref"] = "draft"
        self.write_lesson()
        self.publish()
        self.git("tag", "draft")
        with self.assertRaisesRegex(ValidationError, "Unexpected release tag"):
            validate_book(self.root)

    def test_missing_release_tag_is_rejected(self) -> None:
        with self.assertRaisesRegex(ValidationError, "Git reference check failed"):
            validate_book(self.root)

    def test_missing_declared_method_is_rejected(self) -> None:
        self.lesson["entrypoint"] = "src/Main.java#notDeclared"
        self.write_lesson()
        with self.assertRaisesRegex(ValidationError, "Missing Java method or region"):
            validate_book(self.root, {"E00"})

    def test_accepts_package_visible_junit_and_static_methods(self) -> None:
        self.write("src/QuantityTest.java", "final class QuantityTest {\n"
                   "    @Test\n"
                   "    void productionOverflowLeavesStateUnchanged()\n"
                   "            throws IOException, IllegalStateException {\n"
                   "        assertEquals(0, helper());\n"
                   "    }\n"
                   "    static final int helper() { return 0; }\n}\n")
        for symbol in ("productionOverflowLeavesStateUnchanged", "helper"):
            with self.subTest(symbol=symbol):
                self.assertEqual(self.root / "src/QuantityTest.java",
                                 lesson_path(self.root, f"src/QuantityTest.java#{symbol}"))

    def test_same_named_calls_are_not_method_declarations(self) -> None:
        self.write("src/QuantityTest.java", "final class QuantityTest {\n"
                   "    public int caller() {\n"
                   "        return productionOverflowLeavesStateUnchanged();\n"
                   "    }\n"
                   "    void anotherCaller() {\n"
                   "        productionOverflowLeavesStateUnchanged();\n"
                   "    }\n}\n")
        with self.assertRaisesRegex(ValidationError, "Missing Java method or region"):
            lesson_path(self.root,
                        "src/QuantityTest.java#productionOverflowLeavesStateUnchanged")


if __name__ == "__main__":
    unittest.main()
