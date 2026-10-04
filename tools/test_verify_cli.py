"""Tests of the CLI verifier; business checks run via verify_cli.py --classes."""
from __future__ import annotations

import subprocess
from pathlib import Path
import unittest
from unittest.mock import patch

from verify_cli import Scenario, assert_cli_result, lines, run_scenario, scenarios


class CliVerifierTest(unittest.TestCase):
    def result(self, output: str, exit_code: int = 0,
               error_output: str = "") -> subprocess.CompletedProcess[str]:
        return subprocess.CompletedProcess(["java"], exit_code, output, error_output)

    def test_accepts_exact_success_output(self) -> None:
        scenario = Scenario("exact", "", "STOCK WOOD 80\n", 0, ())
        assert_cli_result(scenario, self.result("STOCK WOOD 80\n"))

    def test_rejects_wrong_success_state(self) -> None:
        scenario = Scenario("exact", "", "STOCK WOOD 80\n", 0, ())
        with self.assertRaisesRegex(AssertionError, "Line 1"):
            assert_cli_result(scenario, self.result("STOCK WOOD 81\n"))

    def test_accepts_error_text_but_checks_category_and_state(self) -> None:
        scenario = Scenario("error", "", lines("ERROR INSUFFICIENT_STOCK <message>", "STOCK WOOD 80"), 1, ())
        assert_cli_result(scenario, self.result(lines("ERROR INSUFFICIENT_STOCK requires 81, has 80",
                                                     "STOCK WOOD 80"), 1))

    def test_rejects_wrong_error_category(self) -> None:
        scenario = Scenario("error", "", "ERROR INSUFFICIENT_STOCK <message>\n", 1, ())
        with self.assertRaisesRegex(AssertionError, "Line 1"):
            assert_cli_result(scenario, self.result("ERROR STATE_CONFLICT already complete\n", 1))

    def test_rejects_empty_error_message(self) -> None:
        scenario = Scenario("error", "", "ERROR INVALID_INPUT <message>\n", 1, ())
        for output in ("ERROR INVALID_INPUT \n", "ERROR INVALID_INPUT    \n"):
            with self.subTest(output=output), self.assertRaises(AssertionError):
                assert_cli_result(scenario, self.result(output, 1))

    def test_rejects_invalid_expected_category(self) -> None:
        scenario = Scenario("error", "", "ERROR UNKNOWN <message>\n", 1, ())
        with self.assertRaisesRegex(AssertionError, "Invalid expected error marker"):
            assert_cli_result(scenario, self.result("ERROR UNKNOWN something\n", 1))

    def test_rejects_missing_and_extra_output(self) -> None:
        scenario = Scenario("exact", "", "STOCK WOOD 80\n", 0, ())
        for output in ("", "STOCK WOOD 80\nextra\n"):
            with self.subTest(output=output), self.assertRaisesRegex(AssertionError, "line count"):
                assert_cli_result(scenario, self.result(output))

    def test_rejects_wrong_exit_code(self) -> None:
        scenario = Scenario("error", "", "ERROR INVALID_INPUT <message>\n", 1, ())
        with self.assertRaisesRegex(AssertionError, "Expected exit 1"):
            assert_cli_result(scenario, self.result("ERROR INVALID_INPUT unknown command\n"))

    def test_rejects_stderr(self) -> None:
        scenario = Scenario("exact", "", "STOCK WOOD 80\n", 0, ())
        with self.assertRaisesRegex(AssertionError, "empty stderr"):
            assert_cli_result(scenario, self.result("STOCK WOOD 80\n", error_output="warning\n"))

    def test_rejects_missing_final_newline(self) -> None:
        scenario = Scenario("exact", "", "STOCK WOOD 80\n", 0, ())
        with self.assertRaises(AssertionError):
            assert_cli_result(scenario, self.result("STOCK WOOD 80"))

    def test_fixture_and_boundary_table_covers_current_invariants(self) -> None:
        cases = scenarios()
        self.assertEqual(len(cases), len({case.name for case in cases}))
        covered = {invariant for case in cases for invariant in case.invariants}
        self.assertEqual({f"INV-{number:02}" for number in range(1, 9)}, covered)
        for case in cases:
            with self.subTest(scenario=case.name):
                self.assertTrue(case.commands.endswith("\n"))
                self.assertTrue(case.expected_output.endswith("\n"))
                self.assertIn(case.exit_code, (0, 1))
                command_count = sum(bool(line.strip()) and not line.lstrip().startswith("#")
                                    for line in case.commands.splitlines())
                self.assertEqual(command_count, len(case.expected_output.splitlines()))
                has_error = any(line.startswith("ERROR ") for line in case.expected_output.splitlines())
                self.assertEqual(has_error, case.exit_code == 1)

    def test_classes_execution_keeps_existing_entry_point(self) -> None:
        scenario = Scenario("classes", "stock WOOD\n", "STOCK WOOD 80\n", 0, ())
        classes = Path("compiled classes")
        with patch("verify_cli.subprocess.run", return_value=self.result("STOCK WOOD 80\n")) as run:
            run_scenario(scenario, classes, "java")
        self.assertEqual(["java", "-Dfile.encoding=UTF-8", "-cp", str(classes), "factoryos.FactoryOS"],
                         run.call_args.args[0])
        self.assertEqual(scenario.commands, run.call_args.kwargs["input"])
        self.assertFalse(run.call_args.kwargs["check"])

    def test_jar_execution_checks_same_contract_without_classpath_entry(self) -> None:
        scenario = Scenario("jar", "stock WOOD\n", "STOCK WOOD 80\n", 0, ())
        jar = Path("executable jar.jar")
        with patch("verify_cli.subprocess.run", return_value=self.result("STOCK WOOD 79\n")) as run:
            with self.assertRaisesRegex(AssertionError, "Line 1"):
                run_scenario(scenario, jar, "java", jar=True)
        self.assertEqual(["java", "-Dfile.encoding=UTF-8", "-jar", str(jar)], run.call_args.args[0])
        self.assertEqual(scenario.commands, run.call_args.kwargs["input"])


if __name__ == "__main__":
    unittest.main()
