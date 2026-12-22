"""Keep emulator matrix, shell dispatch and actual screenshot assertions in sync."""
import pathlib
import re
import unittest

if __package__:
    from .check_direct_results import check_results, direct_tests
else:
    from check_direct_results import check_results, direct_tests

ROOT = pathlib.Path(__file__).resolve().parents[1]


class UiAuditContractTests(unittest.TestCase):
    def test_direct_suite_requires_every_case_once(self):
        names = sorted(direct_tests())
        self.assertIn("com.scm.party.ScmDirectUiTest#cinemaPlaybackModes", names)
        self.assertIn("com.scm.party.ScmDirectHistoryTest#onlyRepairMissingDeviceOnce", names)

        def report(cases):
            lines = []
            for name in cases:
                suite, method = name.split("#")
                lines += ["INSTRUMENTATION_STATUS: class=" + suite,
                          "INSTRUMENTATION_STATUS: test=" + method,
                          "INSTRUMENTATION_STATUS_CODE: 0"]
            lines += [f"OK ({len(cases)} tests)", "", "INSTRUMENTATION_CODE: -1"]
            return "\r\n".join(lines)

        good = report(names)
        check_results(good, names)
        more = names + ["com.scm.party.ScmDirectUiTest#anotherScenario"]
        check_results(report(more), more)
        for bad in (report(names[:-1]), report(names[1:] + [names[-1]]),
                    good.replace("STATUS_CODE: 0", "STATUS_CODE: -3", 1),
                    good.replace("STATUS_CODE: 0", "STATUS_CODE: -2", 1),
                    good.split("OK (")[0], good.replace("CODE: -1", "CODE: 0")):
            with self.assertRaises(ValueError):
                check_results(bad, names)

    def test_every_matrix_case_has_test_and_screenshot(self):
        workflow = (ROOT / ".github/workflows/android-ui-audit.yml").read_text()
        script = (ROOT / "tools/ui_audit.sh").read_text()
        source = (ROOT / "app/src/androidTest/java/com/scm/party/GoldEmeraldUiTest.kt").read_text()
        cases = [x.strip() for x in re.search(r"case: \[([^\]]+)\]", workflow).group(1).split(",")]
        pairs = re.findall(r"^\s*(\w+)\) screenshot=([^\s]+) ;;", script, re.M)
        mappings = dict(pairs)
        self.assertEqual(len(pairs), len(mappings), "Duplicate shell audit case")
        self.assertEqual(len(cases), len(set(cases)), "Duplicate workflow audit case")
        self.assertEqual(set(cases), set(mappings))
        for case in cases:
            with self.subTest(case=case):
                match = re.search(r"@Test fun " + re.escape(case) + r"\(.*?(?=@Test fun |\Z)", source, re.S)
                self.assertIsNotNone(match, "Missing instrumentation test")
                if mappings[case] == "-":
                    self.assertEqual(case, "localCacheEncryptionAndSessionIsolation")
                    continue
                name = pathlib.Path(mappings[case]).stem
                self.assertIn('shot("' + name + '")', match.group(), "Missing required real screenshot")


if __name__ == "__main__":
    unittest.main()
