"""Exercise the exact certificate and package gate embedded in the workflow."""
import io
import os
import textwrap
import unittest
from pathlib import Path
from unittest.mock import patch

WORKFLOW = Path(__file__).resolve().parents[1] / '.github/workflows/publish-approved-release.yml'
SIGNER = 'ab' * 32
CERT = 'Signer #1 certificate SHA-256 digest: ' + SIGNER + '\n'
BADGING = "package: name='com.scm.party' versionCode='215' versionName='0.215.0-alpha'\n"


class ApprovedReleaseVerificationTests(unittest.TestCase):
    def run_gate(self, cert=CERT, badging=BADGING, expected=SIGNER):
        workflow=WORKFLOW.read_text(encoding='utf-8')
        block=workflow.rsplit("python3 - <<'PY'",1)[1].split('\n          PY',1)[0]
        script=textwrap.dedent(block)
        files={'/tmp/scm-certs.txt':cert,'/tmp/scm-badging.txt':badging}
        def fake_open(path,*args,**kwargs): return io.StringIO(files[path])
        with patch.dict(os.environ,{'EXPECTED_SIGNER':expected,'SCM_VERSION':'0.215.0-alpha','SCM_TAG':'android-v215'}), patch('builtins.open',fake_open):
            exec(compile(script,str(WORKFLOW),'exec'),{})

    def test_correct_release_is_accepted(self):
        self.run_gate()

    def test_other_or_multiple_certificates_are_rejected(self):
        with self.assertRaises(SystemExit): self.run_gate(expected='cd'*32)
        with self.assertRaises(SystemExit): self.run_gate(cert=CERT+CERT.replace('#1','#2'))

    def test_debuggable_or_other_package_is_rejected(self):
        with self.assertRaises(SystemExit): self.run_gate(badging=BADGING+'application-debuggable\n')
        with self.assertRaises(SystemExit): self.run_gate(badging=BADGING.replace('com.scm.party','com.other'))


if __name__=='__main__': unittest.main()
