import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch
import build_apk as b

CODE, VERSION = 81, '0.81.0-alpha'
SHA = 'ab' * 32
CERTS = 'Signer #1 certificate SHA-256 digest: ' + SHA + '\n'
BADGING = f"package: name='com.scm.party' versionCode='{CODE}' versionName='{VERSION}'\n"

class BuildChecks(unittest.TestCase):
    def verify(self, badging=BADGING, certs=CERTS, release=True, expected=SHA):
        return b.verify_output(badging, certs, CODE, VERSION, release, expected)

    def test_release(self): self.assertEqual(self.verify()['signer_sha256'], SHA)
    def test_debug(self): self.assertTrue(self.verify(BADGING+'application-debuggable\n', release=False)['debuggable'])
    def test_wrong_package(self):
        with self.assertRaises(b.BuildError): self.verify(BADGING.replace('com.scm.party','com.other'))
    def test_wrong_code(self):
        with self.assertRaises(b.BuildError): self.verify(BADGING.replace(f"'{CODE}'", f"'{CODE-1}'"))
    def test_wrong_version(self):
        with self.assertRaises(b.BuildError): self.verify(BADGING.replace(VERSION,'other'))
    def test_missing_package(self):
        with self.assertRaises(b.BuildError): self.verify('')
    def test_release_debuggable(self):
        with self.assertRaises(b.BuildError): self.verify(BADGING+'application-debuggable\n')
    def test_debug_not_debuggable(self):
        with self.assertRaises(b.BuildError): self.verify(release=False)
    def test_wrong_certificate(self):
        with self.assertRaises(b.BuildError): self.verify(expected='ff'*32)
    def test_missing_certificate(self):
        with self.assertRaises(b.BuildError): self.verify(certs='')
    def test_multiple_certificates(self):
        with self.assertRaises(b.BuildError): self.verify(certs=CERTS+CERTS.replace('#1','#2'))
    def test_bad_fingerprint(self):
        with self.assertRaises(b.BuildError): self.verify(expected='abc')
    def test_colon_fingerprint(self): self.assertEqual(b.fingerprint(':'.join(['AB']*32)), SHA)
    def test_version(self):
        # Test the parser with independent fixture values, not the current release.
        with tempfile.TemporaryDirectory() as d:
            root=Path(d)
            (root/'app').mkdir()
            source=root/'app/build.gradle.kts'
            source.write_text('android {\n    versionCode = 123\n    versionName = "1.23.0-alpha"\n}\n',encoding='utf-8')
            with patch.object(b,'ROOT',root):
                self.assertEqual(b.version_info(),(123,'1.23.0-alpha'))
                source.write_text('android {}',encoding='utf-8')
                with self.assertRaises(b.BuildError): b.version_info()

    def test_current_version_is_valid(self):
        code,name=b.version_info()
        self.assertGreater(code,0)
        self.assertLessEqual(code,2147483647)
        self.assertRegex(name,r'^[A-Za-z0-9._+-]{1,40}
    def test_sdk_conflict(self):
        with self.assertRaises(b.BuildError): b.sdk_path({'ANDROID_HOME':'/x','ANDROID_SDK_ROOT':'/y'})
    def test_sdk_same(self): self.assertEqual(b.sdk_path({'ANDROID_HOME':'/x','ANDROID_SDK_ROOT':'/x'}), Path('/x').resolve())
    def test_digest(self):
        with tempfile.TemporaryDirectory() as d:
            p=Path(d)/'a'; p.write_bytes(b'abc')
            self.assertEqual(b.digest(p),'ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad')
    def test_missing_tools(self):
        with tempfile.TemporaryDirectory() as d, patch.object(b.shutil,'which',return_value=None):
            with self.assertRaisesRegex(b.BuildError,'Missing prerequisites'): b.preflight({'ANDROID_HOME':d},'check')

if __name__=='__main__': unittest.main()
)
    def test_sdk_conflict(self):
        with self.assertRaises(b.BuildError): b.sdk_path({'ANDROID_HOME':'/x','ANDROID_SDK_ROOT':'/y'})
    def test_sdk_same(self): self.assertEqual(b.sdk_path({'ANDROID_HOME':'/x','ANDROID_SDK_ROOT':'/x'}), Path('/x').resolve())
    def test_digest(self):
        with tempfile.TemporaryDirectory() as d:
            p=Path(d)/'a'; p.write_bytes(b'abc')
            self.assertEqual(b.digest(p),'ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad')
    def test_missing_tools(self):
        with tempfile.TemporaryDirectory() as d, patch.object(b.shutil,'which',return_value=None):
            with self.assertRaisesRegex(b.BuildError,'Missing prerequisites'): b.preflight({'ANDROID_HOME':d},'check')

if __name__=='__main__': unittest.main()
