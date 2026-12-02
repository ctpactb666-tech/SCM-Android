#!/usr/bin/env python3
"""Build original, silent, looping city illustrations for the four SCM phases.
No network, downloaded stock footage or additional Python dependencies.
Requires FFmpeg with libx264. Optional authored MP4 overrides are preserved.
"""
from pathlib import Path
import math
import random
import shutil
import subprocess
import sys
import tempfile

W,H=720,1280
PHASES={
    "dawn": ((22,35,65),(189,108,99),(249,187,115),(43,62,74),(249,193,118)),
    "day": ((39,91,137),(110,164,188),(214,220,192),(43,71,81),(239,224,172)),
    "sunset": ((30,29,71),(173,67,83),(251,153,87),(38,43,66),(255,174,94)),
    "night": ((5,12,24),(12,37,48),(42,71,78),(12,31,34),(115,228,176)),
}
def mix(a,b,t): return tuple(int(x+(y-x)*t) for x,y in zip(a,b))
def clamp(x): return max(0,min(255,int(x)))
def rect(buf,x,y,w,h,color):
    x0=max(0,int(x));x1=min(W,int(x+w));y0=max(0,int(y));y1=min(H,int(y+h))
    if x1<=x0 or y1<=y0:return
    row=bytes(color)*(x1-x0)
    for yy in range(y0,y1):
        a=(yy*W+x0)*3;buf[a:a+len(row)]=row
def line(buf,x0,y0,x1,y1,color,th=1):
    steps=max(abs(int(x1-x0)),abs(int(y1-y0)),1)
    for i in range(steps+1):
        t=i/steps;rect(buf,x0+(x1-x0)*t,y0+(y1-y0)*t,th,th,color)
def scene(name,colors,output):
    sky,mid,horizon,base,light=colors
    rng=random.Random(286)
    buf=bytearray(W*H*3)
    sunx,suny=(470,665) if name=="dawn" else (160,690) if name=="sunset" else (510,260)
    for y in range(H):
        t=min(1,y/760)
        shade=mix(sky,mid,t*2) if t<.5 else mix(mid,horizon,(t-.5)*2)
        for x in range(W):
            dist=((x-sunx)**2+(y-suny)**2)**.5
            glow=max(0,1-dist/(220 if name=="night" else 370))**2
            c=mix(shade,light,glow*(.17 if name=="night" else .48))
            offset=(y*W+x)*3
            buf[offset:offset+3]=bytes(c)
    if name=="night":
        for _ in range(105):
            x=rng.randrange(W);y=rng.randrange(520)
            rect(buf,x,y,1+rng.randrange(2),1,mix(sky,(216,230,224),rng.uniform(.25,.7)))
    else:
        radius=48 if name!="day" else 32
        for y in range(suny-radius,suny+radius):
            dx=int(math.sqrt(max(0,radius*radius-(y-suny)**2)))
            rect(buf,sunx-dx,y,dx*2,1,mix(light,(255,239,195),.55))
    # Three layers of an original waterfront skyline with detailed window bands.
    for layer,(ground,lo,hi,widths) in enumerate([(923,130,330,(22,57)),(1050,200,500,(42,92)),(1160,210,580,(55,115))]):
        x=-30
        while x<W:
            w=rng.randint(*widths);h=rng.randint(lo,hi);y=ground-h
            color=mix(base,sky,.31 if layer==0 else .12 if layer==1 else 0)
            color=mix(color,(3,14,17),layer*.19)
            rect(buf,x,y,w,h,color)
            rect(buf,x+w*.75,y,w*.25,h,mix(color,(3,12,16),.37))
            rect(buf,x,y,w,2,mix(color,horizon,.35))
            if rng.random()<.30:
                rect(buf,x+w//3,y-18,w//3,18,color)
                rect(buf,x+w//2,y-39,2,22,mix(color,horizon,.2))
            if layer:
                for yy in range(y+13,ground-12,16 if layer==1 else 22):
                    for xx in range(x+6,x+int(w*.72)-6,11 if layer==1 else 15):
                        chance=.52 if name in ("night","sunset","dawn") else .18
                        if rng.random()<chance:
                            window=mix(color,light,rng.uniform(.28,.78))
                            rect(buf,xx,yy,5 if layer==1 else 8,6 if layer==1 else 9,window)
                        else:
                            rect(buf,xx,yy,5,7,mix(color,mid,.13))
            x+=w+rng.randint(3,13)
    # River, bridge and soft vertical light reflections.
    rect(buf,0,1150,W,H-1150,mix(base,sky,.22))
    for k in range(180):
        x=rng.randrange(W);y=rng.randrange(1154,H);width=rng.randint(3,48)
        rect(buf,x,y,width,1,mix(base,light,rng.uniform(.04,.31)))
    rect(buf,0,1124,W,8,mix(base,(4,9,13),.45))
    for x in range(14,W,56):
        rect(buf,x,1084,2,40,mix(base,light,.3));rect(buf,x-4,1083,10,3,mix(base,light,.75))
    output.write_bytes(f"P6\n{W} {H}\n255\n".encode()+buf)

def main():
    out=Path(sys.argv[1]);out.mkdir(parents=True,exist_ok=True)
    ffmpeg=shutil.which("ffmpeg")
    if not ffmpeg:raise SystemExit("Install FFmpeg (libx264) to build the embedded SCM city videos.")
    override=Path(__file__).resolve().parents[1]/"app/src/main/assets/scm_city"
    with tempfile.TemporaryDirectory() as td:
        for name,colors in PHASES.items():
            dest=out/(name+".mp4")
            if (override/dest.name).is_file():
                if dest.exists():dest.unlink()
                continue
            poster=Path(td)/(name+".ppm");scene(name,colors,poster)
            # Slow continuous pan/zoom, returning to the same position at the loop boundary.
            vf="zoompan=z='1.045+0.014*(1-cos(2*PI*on/192))':x='iw/2-iw/zoom/2+8*sin(2*PI*on/192)':y='ih/2-ih/zoom/2':d=192:s=720x1280:fps=24,format=yuv420p"
            subprocess.run([ffmpeg,"-hide_banner","-loglevel","error","-y","-i",str(poster),"-vf",vf,"-frames:v","192","-an","-c:v","libx264","-preset","fast","-crf","23","-movflags","+faststart",str(dest)],check=True)
            print("SCM city:",dest.name,dest.stat().st_size,"bytes")
if __name__=="__main__":main()
