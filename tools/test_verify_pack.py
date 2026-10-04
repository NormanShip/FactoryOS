"""Small tests for the publishing checks, independent from business-code tests."""
from pathlib import Path
import tempfile
import unittest

from verify_pack import ValidationError, contained_path, validate_markdown


class PublishingChecksTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)

    def write(self, name, text):
        path = self.root / name
        path.write_text(text, encoding="utf-8", newline="\n")
        return path

    def test_accepts_matching_source_block(self):
        self.write("Example.java", "// region behavior\n    return 1;\n// endregion behavior\n")
        doc = self.write("chapter.md", "# Chapter\n\n<!-- code: Example.java#behavior -->\n"
                         "```java\nreturn 1;\n```\n<!-- /code -->\n")
        self.assertEqual(1, validate_markdown(self.root, doc))

    def test_rejects_source_drift(self):
        self.write("Example.java", "// region behavior\nreturn 1;\n// endregion behavior\n")
        doc = self.write("chapter.md", "# Chapter\n\n<!-- code: Example.java#behavior -->\n"
                         "```java\nreturn 2;\n```\n<!-- /code -->\n")
        with self.assertRaisesRegex(ValidationError, "drift"):
            validate_markdown(self.root, doc)

    def test_ignores_protocol_examples_inside_fence(self):
        doc = self.write("chapter.md", "# Chapter\n\n```text\n"
                         "<!-- code: not-a-file.java#behavior -->\n"
                         "example text\n<!-- /code -->\n```\n")
        self.assertEqual(0, validate_markdown(self.root, doc))

    def test_rejects_missing_relative_link(self):
        doc = self.write("chapter.md", "# Chapter\n\n[Missing](missing.md)\n")
        with self.assertRaisesRegex(ValidationError, "Missing path"):
            validate_markdown(self.root, doc)

    def test_rejects_second_heading_one(self):
        doc = self.write("chapter.md", "# Chapter\n# Another chapter\n")
        with self.assertRaisesRegex(ValidationError, "one H1"):
            validate_markdown(self.root, doc)

    def test_rejects_path_escape(self):
        with self.assertRaisesRegex(ValidationError, "escapes"):
            contained_path(self.root, self.root, "../outside")

    def test_rejects_unclosed_code_fence(self):
        doc = self.write("chapter.md", "# Chapter\n```java\nreturn 1;\n")
        with self.assertRaisesRegex(ValidationError, "Unclosed"):
            validate_markdown(self.root, doc)


if __name__ == "__main__":
    unittest.main()
