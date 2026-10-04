"""Prove E02 moved E01 business source without changing its bytes or fixtures."""
from pathlib import Path
import subprocess


def main() -> int:
    sources = sorted(Path("src/main/java/factoryos").glob("*.java"))
    if len(sources) != 9:
        raise AssertionError("Expected the nine concrete E01 Java files")
    for source in sources:
        previous = subprocess.run(["git", "show", f"era-01:src/factoryos/{source.name}"],
                                  capture_output=True, check=True).stdout
        if source.read_bytes() != previous:
            raise AssertionError(f"Business source changed during migration: {source}")
    fixtures = sorted(Path("fixtures").glob("*.txt"))
    for fixture in fixtures:
        previous = subprocess.run(["git", "show", f"era-00:{fixture.as_posix()}"],
                                  capture_output=True, check=True).stdout
        if fixture.read_bytes() != previous:
            raise AssertionError(f"CLI contract changed: {fixture}")
    print(f"PASS {len(sources)} business sources byte-identical to era-01")
    print(f"PASS {len(fixtures)} fixtures byte-identical to era-00")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
