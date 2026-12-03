#!/usr/bin/env python3
"""Package approved static city photographs, without replacing them with generated art."""
from pathlib import Path
import hashlib
import sys
import zipfile

EXPECTED_SHA256 = {
    "dawn.jpg": "28d4ca22878c66dea5bd5f5e4c95d26829b2cda846cbe196ddb38838c74fe813",
    "day.jpg": "4d2a34ab33dd236848122c1649c1710f934201371db81ccff4f8116c313a64b9",
    "sunset.jpg": "728cfc63057351f5654d07628a424b5e5be153dbe04d3f1455a4c957142a2fe9",
    "night.jpg": "5ecd1eb19741653ce7d84d9eaa1ae226276bc63eb84a58bb325c05aa553b108a",
}

def package(archive, output):
    output.mkdir(parents=True, exist_ok=True)
    for name in EXPECTED_SHA256:
        path=output/name
        if path.exists(): path.unlink()
    if not archive.is_file():
        print("Approved city photo archive absent. Code-only build; release verification must fail.")
        return False
    with zipfile.ZipFile(archive) as z:
        names=z.namelist()
        if len(names)!=len(EXPECTED_SHA256) or set(names)!=set(EXPECTED_SHA256):
            raise ValueError("Expected exactly four approved JPG photos")
        photos={}
        for name,digest in EXPECTED_SHA256.items():
            info=z.getinfo(name)
            if not 0<info.file_size<=4*1024*1024: raise ValueError(name+": invalid size")
            raw=z.read(name)
            if hashlib.sha256(raw).hexdigest()!=digest: raise ValueError(name+": checksum mismatch")
            photos[name]=raw
        for name,raw in photos.items(): (output/name).write_bytes(raw)
    return True

if __name__=="__main__":
    root=Path(__file__).resolve().parents[1]
    package(root/"SCM_Original_City_Photos.zip",Path(sys.argv[1]))
