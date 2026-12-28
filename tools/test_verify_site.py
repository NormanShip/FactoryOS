from pathlib import Path
import tempfile
import unittest

from verify_site import verify_site


class RenderedSiteTest(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.dist = Path(temp.name)
        (self.dist / "index.html").write_text(
            '<a href="/FactoryOS/E08/README.html#%E6%80%A7%E8%83%BD">E08</a>'
            '<a href="https://github.com/NormanShip/FactoryOS">Source</a>', encoding="utf-8")
        self.lesson = self.dist / "E08"
        self.lesson.mkdir()
        (self.lesson / "README.html").write_text(
            '<h2 id="性能">Query</h2><a href="../">Home</a><a href="sample.json">Data</a>',
            encoding="utf-8")
        (self.lesson / "sample.json").write_text("{}", encoding="utf-8")

    def test_local_assets_and_encoded_anchor_under_project_base(self):
        self.assertEqual(2, verify_site(self.dist))

    def test_missing_download_in_built_site(self):
        (self.lesson / "sample.json").unlink()
        with self.assertRaisesRegex(ValueError, "sample.json"):
            verify_site(self.dist)

    def test_missing_heading_in_rendered_lesson(self):
        (self.lesson / "README.html").write_text("<h2>Query</h2>", encoding="utf-8")
        with self.assertRaisesRegex(ValueError, "README.html#"):
            verify_site(self.dist)
