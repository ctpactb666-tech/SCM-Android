"""Android supports lossless WebP on all SCM targets. Keep the original artwork intact."""
import pathlib, sys, shutil, subprocess
source, target = map(pathlib.Path, sys.argv[1:])
if target.exists():
    shutil.rmtree(target)
target.mkdir(parents=True)
saved = 0
for image in source.glob("drawable*/*.png"):
    size = image.stat().st_size
    if size < 1000000 or image.name.endswith(".9.png"):
        continue
    dest = target / image.parent.name / (image.stem + ".webp")
    dest.parent.mkdir(exist_ok=True)
    subprocess.run(["ffmpeg","-v","error","-i",str(image),"-frames:v","1","-c:v","libwebp","-lossless","1","-pix_fmt","bgra","-compression_level","5",str(dest)],check=True)
    if dest.stat().st_size >= size:
        dest.unlink()
    else:
        saved += size-dest.stat().st_size
print("Lossless artwork savings:", saved)
