#!/usr/bin/env python3
"""Run the FactoryOS CLI contract against one compiled version.

Each scenario starts a new JVM in a temporary directory. Success output is exact;
only an explicitly marked error message may vary. The category, subsequent state,
exit code, output count and empty stderr remain part of the checked contract.
"""
from __future__ import annotations

import argparse
from dataclasses import dataclass
import difflib
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile

ROOT = Path(__file__).resolve().parents[1]
ERROR_CATEGORIES = frozenset({
    "INVALID_INPUT", "DUPLICATE_ID", "NOT_FOUND", "WRONG_KIND", "STATE_CONFLICT",
    "INSUFFICIENT_STOCK", "QUANTITY_OVERFLOW",
})


@dataclass(frozen=True)
class Scenario:
    name: str
    commands: str
    expected_output: str
    exit_code: int
    invariants: tuple[str, ...]


def lines(*values: str) -> str:
    return "\n".join(values) + "\n"


def fixture_scenario(name: str, prefix: str, exit_code: int,
                     invariants: tuple[str, ...]) -> Scenario:
    return Scenario(name, (ROOT / "fixtures" / f"{prefix}-input.txt").read_text(encoding="utf-8"),
                    (ROOT / "fixtures" / f"{prefix}-output.txt").read_text(encoding="utf-8"),
                    exit_code, invariants)


def scenarios() -> tuple[Scenario, ...]:
    return (
        fixture_scenario("golden_path", "golden", 0, ("INV-04", "INV-06")),
        fixture_scenario("refusal_preserves_state", "failures", 1,
                         ("INV-01", "INV-05", "INV-07", "INV-08")),
        Scenario("positive_quantity_and_integer_limit", lines(
            "material add WOOD-BOARD RAW", "material add SHELF PRODUCT",
            "purchase create ZERO WOOD-BOARD 0", "purchase create NEGATIVE WOOD-BOARD -1",
            "purchase create TOO-BIG WOOD-BOARD 2147483648",
            "purchase create FRACTION WOOD-BOARD 1.0", "purchase create TEXT WOOD-BOARD many",
            "production create ZERO-P SHELF WOOD-BOARD 0 1",
            "production create ZERO-R SHELF WOOD-BOARD 1 0",
            "production create NEG-P SHELF WOOD-BOARD -1 1",
            "production create NEG-R SHELF WOOD-BOARD 1 -1",
            "production create BIG-P SHELF WOOD-BOARD 2147483648 1",
            "production create BIG-R SHELF WOOD-BOARD 1 2147483648",
            "purchase show ZERO", "production show ZERO-P", "stock WOOD-BOARD", "stock SHELF",
            "purchase create MAX WOOD-BOARD 2147483647", "purchase receive MAX",
            "stock WOOD-BOARD", "purchase show MAX"), lines(
            "OK material WOOD-BOARD RAW", "OK material SHELF PRODUCT",
            *(["ERROR INVALID_INPUT <message>"] * 11),
            "ERROR NOT_FOUND <message>", "ERROR NOT_FOUND <message>",
            "STOCK WOOD-BOARD 0", "STOCK SHELF 0",
            "OK purchase MAX OPEN", "OK purchase MAX RECEIVED", "STOCK WOOD-BOARD 2147483647",
            "PURCHASE MAX WOOD-BOARD 2147483647 RECEIVED"), 1, ("INV-02", "INV-08")),
        Scenario("identifier_validation", lines(
            "material add lower RAW", "material add 1WOOD RAW", "material add WOOD_BOARD RAW",
            "material add 木板 RAW", "material add " + "A" * 41 + " RAW",
            "material add " + "A" * 40 + " RAW", "stock " + "A" * 40,
            "material add WOOD RAW", "material add SHELF PRODUCT",
            "purchase create bad WOOD 1", "production create bad SHELF WOOD 1 1",
            "purchase receive bad", "production complete bad", "stock bad",
            "stock WOOD", "stock SHELF"), lines(
            *(["ERROR INVALID_INPUT <message>"] * 5),
            "OK material " + "A" * 40 + " RAW", "STOCK " + "A" * 40 + " 0",
            "OK material WOOD RAW", "OK material SHELF PRODUCT",
            *(["ERROR INVALID_INPUT <message>"] * 5), "STOCK WOOD 0", "STOCK SHELF 0"),
            1, ("INV-03", "INV-08")),
        Scenario("syntax_and_arity", lines(
            "   ", "# ignored comment", "unknown", "material", "material add",
            "material add WOOD RAW EXTRA", "material add WOOD UNKNOWN", "stock",
            "purchase receive P EXTRA", "production create T SHELF WOOD 1",
            "production show T EXTRA", "material add WOOD RAW", "stock WOOD # inline",
            "stock WOOD"), lines(*(["ERROR INVALID_INPUT <message>"] * 9),
            "OK material WOOD RAW", "ERROR INVALID_INPUT <message>", "STOCK WOOD 0"),
            1, ("INV-02", "INV-08")),
        Scenario("duplicate_identifiers_preserve_original", lines(
            "material add WOOD RAW", "material add METAL RAW", "material add SHELF PRODUCT",
            "material add WOOD PRODUCT", "purchase create P WOOD 10", "purchase create P METAL 20",
            "purchase show P", "purchase receive P", "stock WOOD", "stock METAL",
            "production create T SHELF WOOD 2 3", "production create T SHELF METAL 9 9",
            "production show T", "production complete T", "stock WOOD", "stock METAL", "stock SHELF"),
            lines("OK material WOOD RAW", "OK material METAL RAW", "OK material SHELF PRODUCT",
            "ERROR DUPLICATE_ID <message>", "OK purchase P OPEN", "ERROR DUPLICATE_ID <message>",
            "PURCHASE P WOOD 10 OPEN", "OK purchase P RECEIVED", "STOCK WOOD 10", "STOCK METAL 0",
            "OK production T OPEN", "ERROR DUPLICATE_ID <message>", "PRODUCTION T SHELF WOOD 2 3 OPEN",
            "OK production T COMPLETED", "STOCK WOOD 4", "STOCK METAL 0", "STOCK SHELF 2"),
            1, ("INV-03", "INV-04", "INV-08")),
        Scenario("unknown_references_leave_no_order", lines(
            "material add WOOD RAW", "material add SHELF PRODUCT", "stock MISSING",
            "purchase create P MISSING 1", "purchase receive P", "purchase show P",
            "production create T MISSING WOOD 1 1", "production create T SHELF MISSING 1 1",
            "production complete T", "production show T", "stock WOOD", "stock SHELF"), lines(
            "OK material WOOD RAW", "OK material SHELF PRODUCT", *(["ERROR NOT_FOUND <message>"] * 8),
            "STOCK WOOD 0", "STOCK SHELF 0"), 1, ("INV-03", "INV-08")),
        Scenario("wrong_material_kind", lines(
            "material add WOOD RAW", "material add SHELF PRODUCT", "purchase create P SHELF 1",
            "production create T WOOD WOOD 1 1", "production create T SHELF SHELF 1 1",
            "purchase show P", "production show T", "stock WOOD", "stock SHELF"), lines(
            "OK material WOOD RAW", "OK material SHELF PRODUCT", *(["ERROR WRONG_KIND <message>"] * 3),
            "ERROR NOT_FOUND <message>", "ERROR NOT_FOUND <message>", "STOCK WOOD 0", "STOCK SHELF 0"),
            1, ("INV-03", "INV-08")),
        Scenario("receipt_overflow_preserves_stock_and_open_order", lines(
            "material add WOOD RAW", "material add METAL RAW", "purchase create MAX WOOD 2147483647",
            "purchase receive MAX", "purchase create EXTRA WOOD 1", "purchase receive EXTRA",
            "stock WOOD", "stock METAL", "purchase show MAX", "purchase show EXTRA"), lines(
            "OK material WOOD RAW", "OK material METAL RAW", "OK purchase MAX OPEN",
            "OK purchase MAX RECEIVED", "OK purchase EXTRA OPEN", "ERROR QUANTITY_OVERFLOW <message>",
            "STOCK WOOD 2147483647", "STOCK METAL 0", "PURCHASE MAX WOOD 2147483647 RECEIVED",
            "PURCHASE EXTRA WOOD 1 OPEN"), 1, ("INV-02", "INV-04", "INV-08")),
        Scenario("multiplication_overflow_does_not_create_task", lines(
            "material add WOOD RAW", "material add SHELF PRODUCT",
            "production create OVER SHELF WOOD 2147483647 2", "production show OVER",
            "stock WOOD", "stock SHELF", "production create MAX SHELF WOOD 2147483647 1",
            "production show MAX"), lines("OK material WOOD RAW", "OK material SHELF PRODUCT",
            "ERROR QUANTITY_OVERFLOW <message>", "ERROR NOT_FOUND <message>",
            "STOCK WOOD 0", "STOCK SHELF 0", "OK production MAX OPEN",
            "PRODUCTION MAX SHELF WOOD 2147483647 1 OPEN"), 1, ("INV-02", "INV-08")),
        Scenario("product_overflow_preserves_both_stocks_and_task", lines(
            "material add WOOD RAW", "material add SHELF PRODUCT", "purchase create MAX WOOD 2147483647",
            "purchase receive MAX", "production create FILL SHELF WOOD 2147483646 1",
            "production complete FILL", "purchase create MORE WOOD 2", "purchase receive MORE",
            "production create OVER SHELF WOOD 2 1", "production complete OVER",
            "stock WOOD", "stock SHELF", "production show OVER", "production show FILL",
            "production create EXACT SHELF WOOD 1 1", "production complete EXACT",
            "stock WOOD", "stock SHELF"), lines("OK material WOOD RAW", "OK material SHELF PRODUCT",
            "OK purchase MAX OPEN", "OK purchase MAX RECEIVED", "OK production FILL OPEN",
            "OK production FILL COMPLETED", "OK purchase MORE OPEN", "OK purchase MORE RECEIVED",
            "OK production OVER OPEN", "ERROR QUANTITY_OVERFLOW <message>", "STOCK WOOD 3",
            "STOCK SHELF 2147483646", "PRODUCTION OVER SHELF WOOD 2 1 OPEN",
            "PRODUCTION FILL SHELF WOOD 2147483646 1 COMPLETED", "OK production EXACT OPEN",
            "OK production EXACT COMPLETED", "STOCK WOOD 2", "STOCK SHELF 2147483647"),
            1, ("INV-02", "INV-06", "INV-08")),
        Scenario("receipt_changes_only_target_material", lines(
            "material add WOOD RAW", "material add METAL RAW", "material add SHELF PRODUCT",
            "purchase create P WOOD 7", "purchase receive P", "stock WOOD", "stock METAL", "stock SHELF"),
            lines("OK material WOOD RAW", "OK material METAL RAW", "OK material SHELF PRODUCT",
            "OK purchase P OPEN", "OK purchase P RECEIVED", "STOCK WOOD 7", "STOCK METAL 0", "STOCK SHELF 0"),
            0, ("INV-04",)),
    )


def assert_cli_result(scenario: Scenario, result: subprocess.CompletedProcess[str]) -> None:
    if result.returncode != scenario.exit_code:
        raise AssertionError(f"Expected exit {scenario.exit_code}, got {result.returncode}\n{result.stdout}{result.stderr}")
    if result.stderr:
        raise AssertionError(f"Expected empty stderr, got:\n{result.stderr}")
    expected_lines = scenario.expected_output.splitlines(keepends=True)
    actual_lines = result.stdout.splitlines(keepends=True)
    if len(expected_lines) != len(actual_lines):
        difference = "".join(difflib.unified_diff(expected_lines, actual_lines,
                                               fromfile="expected", tofile="actual"))
        raise AssertionError("Output line count differs\n" + difference)
    for number, (expected, actual) in enumerate(zip(expected_lines, actual_lines), start=1):
        if expected.endswith(" <message>\n"):
            prefix = expected.removesuffix("<message>\n")
            category = prefix.split()[1] if prefix.startswith("ERROR ") else ""
            if category not in ERROR_CATEGORIES:
                raise AssertionError(f"Invalid expected error marker at line {number}: {expected!r}")
            if not actual.startswith(prefix) or not actual.endswith("\n") or not actual[len(prefix):-1].strip():
                raise AssertionError(f"Line {number}: expected {expected!r}, got {actual!r}")
        elif actual != expected:
            raise AssertionError(f"Line {number}: expected {expected!r}, got {actual!r}")


def run_scenario(scenario: Scenario, classes: Path, java: str, *, jar: bool = False) -> None:
    command = [java, "-Dfile.encoding=UTF-8"]
    command += ["-jar", str(classes)] if jar else ["-cp", str(classes), "factoryos.FactoryOS"]
    with tempfile.TemporaryDirectory(prefix="factoryos-cli-") as temporary:
        result = subprocess.run(command,
                                cwd=temporary, input=scenario.commands, text=True, encoding="utf-8",
                                capture_output=True, check=False, timeout=15)
    assert_cli_result(scenario, result)


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    target_group = parser.add_mutually_exclusive_group(required=True)
    target_group.add_argument("--classes", type=Path, help="Compiled FactoryOS classes directory")
    target_group.add_argument("--jar", type=Path, help="Executable FactoryOS JAR file")
    parser.add_argument("--java", default="java", help="Java executable (default: PATH java)")
    parser.add_argument("--workflow", action="store_true", help="Also run controlled workflow, reservations and warehouse transfers")
    args = parser.parse_args()
    using_jar = args.jar is not None
    target = (args.jar if using_jar else args.classes).resolve()
    if using_jar and not target.is_file():
        parser.error("--jar must identify an existing executable JAR file")
    if not using_jar and not (target / "factoryos" / "FactoryOS.class").is_file():
        parser.error("--classes must contain factoryos/FactoryOS.class")
    java = shutil.which(args.java)
    if java is None:
        parser.error(f"Java executable not found: {args.java}")
    failed = 0
    cases = scenarios()
    if args.workflow:
        cases += (fixture_scenario("controlled_workflow", "workflow", 0,
                                   ("INV-01", "INV-06", "INV-08")),
                  fixture_scenario("stock_reservation", "reservation", 0,
                                   ("INV-01", "INV-06", "INV-08")),
                  fixture_scenario("stock_reservation_refusals", "reservation-failures", 1,
                                   ("INV-01", "INV-05", "INV-07", "INV-08")),
                  fixture_scenario("warehouse_transfer", "warehouse", 0,
                                   ("INV-01", "INV-06", "INV-08")),
                  fixture_scenario("warehouse_refusals", "warehouse-failures", 1,
                                   ("INV-01", "INV-05", "INV-07", "INV-08")),
                  fixture_scenario("controlled_refusals", "workflow-failures", 1,
                                   ("INV-01", "INV-05", "INV-07", "INV-08")))
    for scenario in cases:
        try:
            run_scenario(scenario, target, java, jar=using_jar)
            print(f"PASS {scenario.name} ({', '.join(scenario.invariants)})")
        except (AssertionError, OSError, subprocess.TimeoutExpired) as error:
            failed += 1
            print(f"FAIL {scenario.name}: {error}", file=sys.stderr)
    print(f"CLI scenarios: {len(cases) - failed} passed, {failed} failed; each used a fresh JVM")
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
