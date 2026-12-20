"""Check fresh local Surefire and PIT outputs before accepting the gate."""
from collections import Counter
from pathlib import Path
import sys
from xml.etree import ElementTree as ET


PIT_STATES = ("KILLED", "SURVIVED", "NO_COVERAGE", "TIMED_OUT")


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
                for path in (target / "surefire-reports").glob("TEST-*.xml"))
    if not tests:
        raise ValueError("No Java tests reported.")
    root = read_root(target / "pit-reports" / "mutations.xml", "mutations", pit_start, pit_end)
    counts = Counter(mutation_status(row) for row in root)
    if not counts:
        raise ValueError("No mutations reported.")
    return tests, counts


def main():
    try:
        target, java_start, java_end, pit_start, pit_end = sys.argv[1:]
        tests, counts = check_reports(Path(target), int(java_start), int(java_end), int(pit_start), int(pit_end))
    except (OSError, ValueError):
        # Do not echo XML, identifiers, paths or exception details into public CI logs.
        raise SystemExit("Check the Java and PIT reports for the current run.") from None
    print(f"Verified reports Java={tests} " + " ".join(f"{state}={counts[state]}" for state in PIT_STATES))


if __name__ == "__main__":
    main()
