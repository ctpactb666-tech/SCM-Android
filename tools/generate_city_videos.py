#!/usr/bin/env python3
"""Package the four user-approved city videos. Never synthesize substitutes."""
from pathlib import Path
import hashlib
import sys
import zipfile

EXPECTED_SHA256 = {
    "dawn.mp4": "2fcf3be53018472c48ce7d49a48c52a2a075a00c415bb9011ce824c5690042ea",
    "day.mp4": "bbe3ad2b1727c2a808b5ab4d1afccf175659517dce4b329d698f4ab2f62360da",
    "sunset.mp4": "70d7f3460dea19c90266ca640d92315a837a8dfad47b8fc4661f445caec00bd6",
    "night.mp4": "2115a6042bd791989415be8b15396a17702c56055cae5ebec9f674644004750c",
}

def package(archive, output):
    output.mkdir(parents=True, exist_ok=True)
    for name in EXPECTED_SHA256:
        path=output/name
        if path.exists(): path.unlink()
    if not archive.is_file():
        print("Original SCM city archive is absent. Test build can use imported videos; release verification will block distribution.")
        return False
    with zipfile.ZipFile(archive) as z:
        names=z.namelist()
        if len(names)!=len(EXPECTED_SHA256) or set(names)!=set(EXPECTED_SHA256):
            raise ValueError("Original SCM city package must contain exactly four approved MP4 files")
        clips={}
        for name,digest in EXPECTED_SHA256.items():
            info=z.getinfo(name)
            if not 0<info.file_size<=12*1024*1024:
                raise ValueError(f"{name}: invalid video size")
            raw=z.read(name)
            if hashlib.sha256(raw).hexdigest()!=digest:
                raise ValueError(f"{name}: original SCM video checksum mismatch")
            clips[name]=raw
        for name,raw in clips.items():
            (output/name).write_bytes(raw)
            print("Original SCM video:",name,len(raw),"bytes")
    return True

if __name__=="__main__":
    root=Path(__file__).resolve().parents[1]
    package(root/"SCM_Original_City_Videos.zip",Path(sys.argv[1]))
