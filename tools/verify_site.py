"""Check the links readers can follow in the built GitHub Pages artifact."""
from html.parser import HTMLParser
from pathlib import Path
import sys
from urllib.parse import unquote, urljoin, urlsplit

DIST = Path(__file__).resolve().parents[1] / "book/.vitepress/dist"
BASE = "/FactoryOS/"


class Page(HTMLParser):
    def __init__(self, html: str):
        super().__init__()
        self.ids: set[str] = set()
        self.links: list[str] = []
        self.feed(html)
        self.close()

    def handle_starttag(self, tag, attrs):
        attributes = dict(attrs)
        if attributes.get("id"):
            self.ids.add(attributes["id"])
        if tag == "a" and attributes.get("href"):
            self.links.append(attributes["href"])


def verify_site(dist: Path) -> int:
    files = {BASE + f.relative_to(dist).as_posix(): f for f in dist.rglob("*") if f.is_file()}
    pages = {path: Page(f.read_text(encoding="utf-8"))
             for path, f in files.items() if f.suffix == ".html"}
    if BASE + "index.html" not in pages:
        raise ValueError("Missing site homepage. Run npm run docs:build first.")
    broken = set()
    for path, page in pages.items():
        for href in page.links:
            url = urlsplit(urljoin(path, href))
            if url.netloc or url.scheme:
                continue
            target = unquote(url.path)
            if target.endswith("/"):
                target += "index.html"
            if target not in files or (target in pages and url.fragment
                                       and unquote(url.fragment) not in pages[target].ids):
                broken.add(f"{path} -> {href}")
    if broken:
        raise ValueError("Broken site links:\n" + "\n".join(sorted(broken)))
    return len(pages)


if __name__ == "__main__":
    try:
        print(f"PASS local links and anchors across {verify_site(DIST)} rendered pages")
    except (OSError, ValueError) as error:
        sys.exit(str(error))
