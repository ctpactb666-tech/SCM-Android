"""Keep emulator matrix, shell dispatch and actual screenshot assertions in sync."""
import pathlib
import re
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[1]


class UiAuditContractTests(unittest.TestCase):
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
