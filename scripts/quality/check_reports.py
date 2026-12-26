"""Check fresh local Surefire and PIT outputs before accepting the gate."""
from collections import Counter
from pathlib import Path
import stat
import sys
import tempfile
from xml.etree import ElementTree as ET


PIT_STATES = ("KILLED", "SURVIVED", "NO_COVERAGE", "TIMED_OUT")
REPORTS = {"java": ("surefire-reports", "TEST-*.xml"), "pit": ("pit-reports", "mutations.xml")}


def filesystem_ms(directory):
    # A closed file samples the same clock as the XML, including on Windows.
    # Keep it beside target because Maven clean removes target itself.
    with tempfile.NamedTemporaryFile(dir=directory, delete=False) as marker:
        path = Path(marker.name)
    try:
        return path.stat().st_mtime_ns // 1_000_000
    finally:
        path.unlink()


def plain_entry(path, expected):
    info = path.lstat()
    return expected(info.st_mode) and not (
        hasattr(info, "st_file_attributes") and info.st_file_attributes & stat.FILE_ATTRIBUTE_REPARSE_POINT)


def report_paths(target, stage):
    folder, pattern = REPORTS[stage]
    directory = target / folder
    for parent in (target.parent, target, directory):
        try:
            if not plain_entry(parent, stat.S_ISDIR):
                raise ValueError("Invalid report directory.")
        except FileNotFoundError:
            return []
    paths = [entry for entry in directory.iterdir() if entry.match(pattern)]
    if any(not plain_entry(entry, stat.S_ISREG) for entry in paths):
        raise ValueError("Invalid report file.")
    return paths


def mark_step(target, stage):
    if not plain_entry(target.parent, stat.S_ISDIR):
        raise ValueError("Invalid report root.")
    if stage != "end":
        if stage not in REPORTS:
            raise ValueError("Unknown report step.")
        # At the filesystem's resolution an old file can share the start tick.
        # Never remove a directory or another step's output.
        for path in report_paths(target, stage):
            path.unlink()
    return filesystem_ms(target.parent)


def number(value):
    if not value or not value.isascii() or not value.isdecimal():
        raise ValueError("Invalid report counter.")
    return int(value)


def read_root(path, tag, started_ms, finished_ms):
    try:
        modified = path.stat().st_mtime_ns // 1_000_000
        if not started_ms <= modified <= finished_ms:
            raise ValueError("Report outside the current step.")
        root = ET.parse(path).getroot()
    except (OSError, ET.ParseError, LookupError) as error:
        raise ValueError("Missing or unreadable report.") from error
    if root.tag != tag:
        raise ValueError("Unexpected report format.")
    return root


def check_suite(suite):
    tests = number(suite.get("tests"))
    cases = suite.findall("testcase")
    unsuccessful = any(number(suite.get(key)) for key in ("errors", "failures", "skipped"))
    if not tests or tests != len(cases) or unsuccessful or number(suite.get("flakes", "0")):
        raise ValueError("Incomplete or unsuccessful Java tests.")
    if any(child.tag not in ("properties", "testcase", "system-out", "system-err") for child in suite):
        raise ValueError("Unknown Java report entry.")
    for properties in suite.findall("properties"):
        if any(prop.tag != "property" or len(prop) for prop in properties):
            raise ValueError("Invalid Java properties.")
    if any(len(node) for tag in ("system-out", "system-err") for node in suite.iter(tag)):
        raise ValueError("Invalid Java console output.")
    for case in cases:
        if not case.get("name", "").strip() or not case.get("classname", "").strip():
            raise ValueError("Missing Java test identity.")
        if any(child.tag not in ("system-out", "system-err") for child in case):
            raise ValueError("Non-passing Java test case.")
    return tests


def mutation_status(row):
    state = row.get("status")
    if row.tag != "mutation" or state not in PIT_STATES:
        raise ValueError("Unknown or unfinished mutation.")
    fields = ("mutatedClass", "mutatedMethod", "mutator", "lineNumber", "killingTest")
    if row.find(".//mutation") is not None:
        raise ValueError("Nested mutation.")
    for key in fields:
        values = row.findall(key)
        if len(values) != 1 or len(values[0]):
            raise ValueError("Invalid mutation structure.")
    if not all((row.findtext(key) or "").strip() for key in fields[:3]):
        raise ValueError("Missing mutation identity.")
    if not number(row.findtext("lineNumber")):
        raise ValueError("Missing mutation location.")
    # PIT also flags a timeout as detected. Never include it in the KILLED bucket.
    expected = "true" if state in ("KILLED", "TIMED_OUT") else "false"
    if row.get("detected") != expected:
        raise ValueError("Inconsistent mutation result.")
    runs = number(row.get("numberOfTestsRun"))
    if (state in ("KILLED", "SURVIVED") and not runs) or (state == "NO_COVERAGE" and runs):
        raise ValueError("Inconsistent test count.")
    if (state == "KILLED") != bool((row.findtext("killingTest") or "").strip()):
        raise ValueError("Inconsistent killing test.")
    return state


def check_reports(target, java_start, java_end, pit_start, pit_end):
    if not 0 <= java_start <= java_end <= pit_start <= pit_end:
        raise ValueError("Invalid report windows.")
    tests = sum(check_suite(read_root(path, "testsuite", java_start, java_end))
                for path in report_paths(target, "java"))
    if not tests:
        raise ValueError("No Java tests reported.")
    pit_files = report_paths(target, "pit")
    if len(pit_files) != 1:
        raise ValueError("Missing PIT report.")
    root = read_root(pit_files[0], "mutations", pit_start, pit_end)
    counts = Counter(mutation_status(row) for row in root)
    if not counts:
        raise ValueError("No mutations reported.")
    return tests, counts


def main():
    try:
        if len(sys.argv) == 3 and sys.argv[1] == "--mark":
            # Cleanup is scoped to this checkout, never a caller-supplied path.
            target = Path(__file__).resolve().parents[2] / "backend" / "target"
            print(mark_step(target, sys.argv[2]))
            return
        target, java_start, java_end, pit_start, pit_end = sys.argv[1:]
        tests, counts = check_reports(Path(target), int(java_start), int(java_end), int(pit_start), int(pit_end))
    except (OSError, ValueError):
        # Do not echo XML, identifiers, paths or exception details into public CI logs.
        raise SystemExit("Check the Java and PIT reports for the current run.") from None
    print(f"Verified reports Java={tests} " + " ".join(f"{state}={counts[state]}" for state in PIT_STATES))


if __name__ == "__main__":
    main()
