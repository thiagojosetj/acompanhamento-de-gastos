"""Small synthetic reports for the final verification step."""
from pathlib import Path
import os
import subprocess
import sys
import tempfile
import unittest

from check_reports import check_reports


CASE = '<testcase name="example" classname="ExampleTest"/>'
SUITE = f'<testsuite tests="1" errors="0" failures="0" skipped="0">{CASE}</testsuite>'


def mutation(state):
    detected = "true" if state in ("KILLED", "TIMED_OUT") else "false"
    runs = 1 if state in ("KILLED", "SURVIVED") else 0
    killer = "ExampleTest" if state == "KILLED" else ""
    return (f'<mutation status="{state}" detected="{detected}" numberOfTestsRun="{runs}">'
            '<mutatedClass>Example</mutatedClass><mutatedMethod>run</mutatedMethod>'
            '<lineNumber>12</lineNumber><mutator>TestMutator</mutator>'
            f'<killingTest>{killer}</killingTest></mutation>')


PIT = f'<mutations partial="true">{mutation("KILLED")}</mutations>'


class ReportTest(unittest.TestCase):
    def setUp(self):
        temporary = tempfile.TemporaryDirectory(prefix="gastos-report-")
        self.addCleanup(temporary.cleanup)
        self.root = Path(temporary.name)
        self.suite = self.root / "surefire-reports" / "TEST-Example.xml"
        self.pit = self.root / "pit-reports" / "mutations.xml"
        for path, body in [(self.suite, SUITE), (self.pit, PIT)]:
            path.parent.mkdir()
            self.write(path, body)

    def write(self, path, contents):
        path.write_text(contents, encoding="utf-8")
        stamp = 2 if path == self.pit else 1
        os.utime(path, (stamp, stamp))

    def check(self):
        return check_reports(self.root, 1000, 1999, 2000, 2999)

    def test_counts_reports_without_turning_timeouts_into_kills(self):
        self.write(self.suite.with_name("TEST-Two.xml"), SUITE)
        states = ["KILLED", "SURVIVED", "NO_COVERAGE", "TIMED_OUT"]
        rows = "".join(mutation(state) for state in states)
        self.write(self.pit, f"<mutations>{rows}</mutations>")
        total, counts = self.check()
        self.assertEqual(total, 2)
        self.assertEqual(counts, dict.fromkeys(states, 1))

    def test_both_reports_are_required_for_this_run(self):
        for path in (self.suite, self.pit):
            with self.subTest(path=path.name):
                data = path.read_text(encoding="utf-8")
                path.unlink()
                with self.assertRaises(ValueError):
                    self.check()
                self.write(path, data)
                os.utime(path, (0, 0))
                with self.assertRaises(ValueError):
                    self.check()
                self.write(path, data)

    def test_mutation_file_predating_the_pit_step_is_stale(self):
        os.utime(self.pit, (1, 1))
        with self.assertRaises(ValueError):
            self.check()

    def test_malformed_or_incomplete_reports(self):
        for path, invalid in [(self.suite, ["", "<testsuite>", "<testsuite/>", "<other/>",
                                           SUITE.replace('tests="1"', 'tests="0"').replace(CASE, ""),
                                           SUITE.replace(CASE, ""), SUITE.replace('tests="1"', 'tests="x"')]),
                              (self.pit, ["", PIT[:-5], "<mutations/>", "<other/>",
                                         "<mutations><mutation/></mutations>", PIT.replace("KILLED", "RUN_ERROR")])]:
            for xml in invalid:
                with self.subTest(xml=xml):
                    self.write(path, xml)
                    with self.assertRaises(ValueError):
                        self.check()
            self.write(path, SUITE if path == self.suite else PIT)

    def test_java_failures_errors_and_skips_in_any_suite(self):
        other = self.suite.with_name("TEST-Other.xml")
        for key in ("failures", "errors", "skipped"):
            for value in ("1", "-1"):
                with self.subTest(key=key, value=value):
                    self.write(other, SUITE.replace(f'{key}="0"', f'{key}="{value}"'))
                    with self.assertRaises(ValueError):
                        self.check()

    def test_an_unsuccessful_case_cannot_hide_behind_zero_counters(self):
        for child in ("error", "failure", "skipped"):
            with self.subTest(child=child):
                self.write(self.suite, SUITE.replace(CASE, CASE.replace("/>", f"><{child}/></testcase>")))
                with self.assertRaises(ValueError):
                    self.check()

    def test_every_suite_needs_cases_and_decimal_counters(self):
        other = self.suite.with_name("TEST-Other.xml")
        for invalid in (SUITE.replace(CASE, "").replace('tests="1"', 'tests="0"'),
                        SUITE.replace('errors="0"', 'errors="0_0"'), SUITE.replace('tests="1"', 'tests="+1"'),
                        SUITE.replace('tests="1"', 'tests="１"'), SUITE.replace('name="example"', 'name=""'),
                        SUITE.replace('classname="ExampleTest"', ''), SUITE.replace(CASE, CASE + '<testcas/>')):
            with self.subTest(xml=invalid):
                self.write(other, invalid)
                with self.assertRaises(ValueError):
                    self.check()

    def test_all_mutations_need_consistent_results_and_locations(self):
        valid = mutation("KILLED")
        for invalid in ("<other/>", '<mutation status="KILLED"/>', valid.replace('detected="true"', 'detected="false"'),
                        valid.replace('numberOfTestsRun="1"', 'numberOfTestsRun="-7"'),
                        valid.replace('numberOfTestsRun="1"', 'numberOfTestsRun="0"'),
                        mutation("NO_COVERAGE").replace('numberOfTestsRun="0"', 'numberOfTestsRun="1"'),
                        mutation("SURVIVED").replace('detected="false"', 'detected="true"'),
                        valid.replace("ExampleTest", ""), valid.replace("<mutatedClass>Example", "<mutatedClass> "),
                        valid.replace("<mutatedMethod>run", "<mutatedMethod>"),
                        valid.replace("<lineNumber>12", "<lineNumber>0"),
                        valid.replace("<mutator>TestMutator", "<mutator>"),
                        valid.replace("</lineNumber>", "</lineNumber><lineNumber>0</lineNumber>"),
                        valid.replace("</mutation>", '<mutation status="RUN_ERROR"/></mutation>')):
            with self.subTest(row=invalid):
                self.write(self.pit, f"<mutations>{valid}{invalid}</mutations>")
                with self.assertRaises(ValueError):
                    self.check()

    def test_java_flake_counter_must_be_zero_when_present(self):
        for count in ("-1", "x", "1"):
            with self.subTest(count=count):
                self.write(self.suite, SUITE.replace("<testsuite ", f'<testsuite flakes="{count}" '))
                with self.assertRaises(ValueError):
                    self.check()
        self.write(self.suite, SUITE.replace("<testsuite ", '<testsuite flakes="0" '))
        self.assertEqual(self.check()[0], 1)

    def test_java_results_cannot_hide_inside_metadata_or_console_output(self):
        output = CASE[:-2] + "><system-out><failure/></system-out></testcase>"
        hidden = '<properties><testcase name="hidden" classname="ExampleTest"><skipped/></testcase></properties>'
        for content in (output, hidden + CASE, '<system-err><error/></system-err>' + CASE):
            with self.subTest(content=content):
                self.write(self.suite, SUITE.replace(CASE, content))
                with self.assertRaises(ValueError):
                    self.check()
        literal = CASE[:-2] + "><system-out>&lt;failure/&gt;</system-out></testcase>"
        self.write(self.suite, SUITE.replace(CASE, '<properties><property name="example" value=""/></properties>' + literal))
        self.assertEqual(self.check()[0], 1)

    def test_pit_result_fields_cannot_contain_nested_elements(self):
        for field in ("lineNumber", "mutatedClass", "mutatedMethod", "mutator", "killingTest"):
            with self.subTest(field=field):
                end = f"</{field}>"
                self.write(self.pit, PIT.replace(end, f"<{field}>0{end}{end}"))
                with self.assertRaises(ValueError):
                    self.check()

    def test_pit_worker_error_is_not_a_kill_even_when_marked_detected(self):
        failed = mutation("TIMED_OUT").replace('status="TIMED_OUT"', 'status="RUN_ERROR"')
        self.write(self.pit, PIT.replace("</mutations>", failed + "</mutations>"))
        with self.assertRaises(ValueError):
            self.check()

    def test_reports_from_after_each_step_are_rejected(self):
        for path in (self.suite, self.pit):
            with self.subTest(report=path.name):
                saved = path.stat().st_mtime_ns
                os.utime(path, (3, 3))
                with self.assertRaises(ValueError):
                    self.check()
                os.utime(path, ns=(saved, saved))

    def test_cli_exits_nonzero_and_does_not_repeat_report_contents(self):
        self.write(self.pit, "<mutations>synthetic-marker")
        command = [sys.executable, "-B", str(Path(__file__).with_name("check_reports.py")),
                   str(self.root), "1000", "1999", "2000", "2999"]
        result = subprocess.run(command, cwd=self.root, capture_output=True)
        self.assertNotEqual(result.returncode, 0)
        self.assertNotIn(b"synthetic-marker", result.stdout + result.stderr)
        self.assertNotIn(b"Traceback", result.stderr)
        self.write(self.pit, PIT)
        result = subprocess.run(command, cwd=self.root, capture_output=True)
        self.assertEqual(result.returncode, 0)
        self.assertIn(b"KILLED=1", result.stdout)


if __name__ == "__main__":
    unittest.main()
