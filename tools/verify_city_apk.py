#!/usr/bin/env python3
"""Verify the bundled background pack from an assembled APK."""
import json
import hashlib
from generate_city_videos import EXPECTED_SHA256
from generate_city_photos import EXPECTED_SHA256 as PHOTO_SHA256
from pathlib import Path
import subprocess
import sys
import tempfile
import zipfile

def main():
    apk=Path(sys.argv[1])
    with zipfile.ZipFile(apk) as z, tempfile.TemporaryDirectory() as td:
        for phase in ("dawn","day","sunset","night"):
            name=f"assets/scm_city/{phase}.mp4"
            info=z.getinfo(name)
            assert info.compress_type==zipfile.ZIP_STORED, f"{name}: must support AssetFileDescriptor"
            assert 0<info.file_size<=12*1024*1024, f"{name}: invalid size"
            file=Path(td)/(phase+".mp4");file.write_bytes(z.read(name))
            assert hashlib.sha256(file.read_bytes()).hexdigest()==EXPECTED_SHA256[phase+'.mp4'], f"{name}: not the approved original SCM clip"
            probe=json.loads(subprocess.check_output(["ffprobe","-v","error","-show_streams","-show_format","-of","json",str(file)],text=True))
            streams=probe["streams"]
            assert len(streams)==1 and streams[0]["codec_name"]=="h264" and streams[0]["codec_type"]=="video", f"{name}: must be silent H.264"
            assert 3<=float(probe["format"]["duration"])<=30, f"{name}: invalid duration"
            subprocess.run(["ffmpeg","-v","error","-xerror","-i",str(file),"-f","null","-"],check=True)
            print(name,info.file_size,"bytes",probe["format"]["duration"],"s: verified")
        for name,digest in PHOTO_SHA256.items():
            path="assets/scm_city_photos/"+name
            raw=z.read(path)
            assert hashlib.sha256(raw).hexdigest()==digest, f"{path}: not approved photo"
            print(path,len(raw),"bytes: verified")
if __name__=="__main__":main()
