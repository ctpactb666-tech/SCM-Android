import hashlib
import tempfile
import unittest
import zipfile
from pathlib import Path
from unittest.mock import patch
import generate_city_videos as city

class OriginalCityPackTests(unittest.TestCase):
    def setUp(self):
        self.temp=tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root=Path(self.temp.name)
        self.archive=self.root/"SCM_Original_City_Videos.zip"
        self.output=self.root/"out"
        self.clips={name:("fixture:"+name).encode() for name in city.EXPECTED_SHA256}
        self.expected={name:hashlib.sha256(raw).hexdigest() for name,raw in self.clips.items()}
        p=patch.object(city,"EXPECTED_SHA256",self.expected);p.start();self.addCleanup(p.stop)

    def write(self,clips):
        with zipfile.ZipFile(self.archive,"w") as z:
            for name,raw in clips.items(): z.writestr(name,raw)

    def test_exact_pack(self):
        self.write(self.clips)
        self.assertTrue(city.package(self.archive,self.output))
        self.assertEqual({p.name:p.read_bytes() for p in self.output.iterdir()},self.clips)

    def test_no_synthetic_fallback(self):
        self.output.mkdir()
        (self.output/"night.mp4").write_bytes(b"old synthetic content")
        self.assertFalse(city.package(self.archive,self.output))
        self.assertEqual(list(self.output.iterdir()),[])

    def test_reject_substitute(self):
        self.write(dict(self.clips,**{"night.mp4":b"not the approved video"}))
        with self.assertRaisesRegex(ValueError,"checksum mismatch"):
            city.package(self.archive,self.output)
        self.assertEqual(list(self.output.iterdir()),[])

    def test_reject_extra_or_missing_file(self):
        self.write(dict(self.clips,**{"extra.mp4":b"extra"}))
        with self.assertRaises(ValueError):city.package(self.archive,self.output)
        self.write({k:v for k,v in self.clips.items() if k!="day.mp4"})
        with self.assertRaises(ValueError):city.package(self.archive,self.output)
