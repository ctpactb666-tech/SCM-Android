"""Exercise the negative signature check and preserve the upgrade gate."""
import os
import subprocess
import tempfile
import unittest
from pathlib import Path

SCRIPT=Path(__file__).resolve().parent/'signed_upgrade_check.sh'


class SignedUpgradeGateTests(unittest.TestCase):
    def run_gate(self, foreign_mode):
        with tempfile.TemporaryDirectory() as tmp:
            root=Path(tmp)
            for name in ('previous.apk','candidate.apk','foreign.apk'): (root/name).touch()
            (root/'upgrade-versions.txt').write_text('214 215\n')
            adb=root/'adb'
            adb.write_text('''#!/bin/sh
if [ "$1" = install ]; then
  case "$*" in
    *foreign.apk*)
      case "$SCM_TEST_FOREIGN" in
        accepted) exit 0;;
        wrong_reason) echo INSTALL_FAILED_INVALID_APK; exit 1;;
        *) echo INSTALL_FAILED_UPDATE_INCOMPATIBLE; exit 1;;
      esac;;
    *candidate.apk*) echo 215 > "$SCM_TEST_DIR/version";;
    *previous.apk*) echo 214 > "$SCM_TEST_DIR/version";;
  esac
  exit 0
fi
if [ "$1" = shell ]; then
  echo "versionCode=$(cat "$SCM_TEST_DIR/version")"
  echo '  userId=10123'
  echo '  firstInstallTime=2026-01-01'
  exit 0
fi
exit 2
''')
            adb.chmod(0o755)
            env=os.environ.copy();env.update(PATH=str(root)+os.pathsep+env['PATH'],SCM_TEST_DIR=str(root),SCM_TEST_FOREIGN=foreign_mode,SCM_EXPECT_FOREIGN_APK='1')
            return subprocess.run(['bash',str(SCRIPT)],cwd=root,env=env,capture_output=True,text=True)

    def test_foreign_signer_is_rejected_and_valid_upgrade_succeeds(self):
        result=self.run_gate('rejected')
        self.assertEqual(result.returncode,0,result.stdout+result.stderr)
        self.assertIn('Foreign-signed update rejected',result.stdout)

    def test_accepted_or_invalid_foreign_apk_fails_gate(self):
        for mode in ('accepted','wrong_reason'):
            with self.subTest(mode=mode):
                result=self.run_gate(mode)
                self.assertNotEqual(result.returncode,0)
                self.assertIn('not rejected for signature mismatch',result.stdout)


if __name__=='__main__': unittest.main()
