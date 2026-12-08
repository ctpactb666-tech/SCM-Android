import hashlib
import json
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch
import importlib.util

ROOT=Path(__file__).resolve().parents[1]
spec=importlib.util.spec_from_file_location('owner_stager',ROOT/'tools'/'stage_owner_candidate.py')
stage=importlib.util.module_from_spec(spec)
spec.loader.exec_module(stage)

class PrivateOwnerStageTests(unittest.TestCase):
    def test_only_complete_matching_release_bundle_is_accepted(self):
        with tempfile.TemporaryDirectory() as tmp:
            directory=Path(tmp)
            data=b'APK fixture content'
            checksum=hashlib.sha256(data).hexdigest()
            (directory/'signed.apk').write_bytes(data)
            metadata=dict(file='signed.apk',size=len(data),sha256=checksum,
                          package='com.scm.party',version_code=160,version_name='0.159.1-alpha')
            (directory/'release.json').write_text(json.dumps(metadata))
            result,actual=stage.release_bundle(directory)
            self.assertEqual(result['version_code'],160)
            self.assertEqual(actual,data)
            metadata['sha256']='0'*64
            (directory/'release.json').write_text(json.dumps(metadata))
            with self.assertRaisesRegex(ValueError,'integrity'):
                stage.release_bundle(directory)

    def test_legacy_or_other_package_cannot_be_staged(self):
        with tempfile.TemporaryDirectory() as tmp:
            folder=Path(tmp)
            raw=b'apk'
            (folder/'signed.apk').write_bytes(raw)
            m=dict(file='signed.apk',size=3,sha256=hashlib.sha256(raw).hexdigest(),
                   package='not.scm.party',version_code=160,version_name='0.159.1-alpha')
            (folder/'release.json').write_text(json.dumps(m))
            with self.assertRaisesRegex(ValueError,'integrity'):
                stage.release_bundle(folder)
            m['package']='com.scm.party'
            m['version_code']=159
            (folder/'release.json').write_text(json.dumps(m))
            with self.assertRaisesRegex(ValueError,'integrity'):
                stage.release_bundle(folder)

if __name__=='__main__':
    unittest.main()
