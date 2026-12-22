"""Verify the AndroidJUnitRunner transcript against the checked-out direct suites."""
from collections import Counter
import pathlib
import re
import sys

SOURCE = pathlib.Path(__file__).resolve().parents[1] / "app/src/androidTest/java/com/scm/party"
SUITES = ("ScmDirectHistoryTest", "ScmDirectUiTest")


def direct_tests():
    expected = set()
    for suite in SUITES:
        source = (SOURCE / (suite + ".kt")).read_text(encoding="utf-8")
        names = re.findall(r"^\s*@Test\s+fun\s+(\w+)\s*\(", source, re.M)
        if not names or len(names) != len(set(names)):
            raise ValueError(f"Missing or duplicate test declarations in {suite}")
        expected.update(f"com.scm.party.{suite}#{name}" for name in names)
    return expected


def check_results(transcript, expected):
    completed = Counter()
    fields = {}
    for line in transcript.splitlines():
        if line.startswith("INSTRUMENTATION_STATUS: "):
            key, _, value = line.partition(": ")[2].partition("=")
            fields[key] = value
        elif line.startswith("INSTRUMENTATION_STATUS_CODE: "):
            code = line.partition(": ")[2].strip()
            test = fields.get("class", "?") + "#" + fields.get("test", "?")
            if code == "0":
                completed[test] += 1
            elif code != "1":
                raise ValueError(f"{test} failed or skipped (status {code})")
            fields.clear()
    required = Counter(expected)
    if completed != required:
        raise ValueError(f"Missing {dict(required-completed)}, unexpected {dict(completed-required)}")
    if not re.search(rf"(?m)^OK \({len(expected)} tests\)\s+INSTRUMENTATION_CODE: -1\s*\Z", transcript):
        raise ValueError(f"Missing successful runner summary for {len(expected)} tests")


if __name__ == "__main__":
    tests = direct_tests()
    check_results(pathlib.Path(sys.argv[1]).read_text(encoding="utf-8"), tests)
    print(f"Verified all {len(tests)} direct chat and cinema tests")
