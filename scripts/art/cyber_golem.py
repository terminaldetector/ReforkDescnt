"""Draw the golem armour sheet directly from the Minecraft ModelPart unwraps."""
from pathlib import Path
import re
from PIL import Image, ImageDraw

MAIN = Path(__file__).resolve().parents[2]/"src/main"
SRC = MAIN/"java/com/terminaldetector/drmd/client/render/CyberGolemRenderer.java"
OUT = MAIN/"resources/assets/drmd/textures/entity/cyber_golem.png"


def panel(d, x, y, w, h, name):
    r, b = x+w-1, y+h-1
    d.rectangle((x,y,r,b),"#dce0ed")
    if min(w,h)<2:
        return
    d.line([(x,b),(x,y),(r,y)],"#ffffff")
    d.line([(x,b),(r,b),(r,y)],"#7a8196")
    if min(w,h)<4:
        return
    d.line((x+1,b-1,r-1,b-1),"#a9b4c7")
    if name in ("BACK", "PACK", "BICEP", "NOZZLE"):
        for i in range(y+2,b-1,2):
            d.line((x+1,i,r-1,i),"#37435c")
    if name in ("PLATE", "MASK", "HELM", "MANTLE", "SHIELD", "BOOT", "CHEST"):
        d.line((x+1,y+1,x+1,b-1),"#c7cbd6")
        for i in (x+1,r-1):
            d.point((i,y+1),"#586376")
            d.point((i,b-1),"#4d5366")
    if name in ("SHIELD","KNEE","MANTLE","CHEST","PLATE","FIST","SHIN","SHOULDER"):
        u,v = (x+r)//2,(y+b)//2
        size = min(w,h)//2-1
        d.line([(u-size,v-1),(u,v+size-1),(u+size,v-1)],"#808da4")
        d.line([(u-size,v),(u,v+size),(u+size,v)],"#ffffff")
    if name in ("CUFF","SHIELD","BICEP","FIN") and h>8:
        d.line((x,y+2,r,y+2),"#515975")
        d.line((x,b-2,r,b-2),"#515975")
        d.line((x+1,b-1,r-1,b-1),"#ffffff")
    if name in ("SOCKET","CRYSTAL"):
        d.rectangle((x+1,y+1,r-1,b-1), "#322b42")
        d.line((x,y,r,b),"#ccc9f7")


def write():
    sheet = Image.new("RGB",(256,256),"#ffffff")
    d = ImageDraw.Draw(sheet)
    assigned=set()
    for name,slot,w,h,z in re.findall(r"(\w+) = part\((\d+),(\d+),(\d+),(\d+)\)",SRC.read_text()):
        slot,w,h,z=map(int,(slot,w,h,z))
        assert slot<32 and 2*(w+z)<=64 and h+z<=32
        if slot==31:
            continue
        assert slot not in assigned
        assigned.add(slot)
        x,y=slot%4*64,slot//4*32
        for a,b,c,e in ((z,0,w,z),(z+w,0,w,z),(0,z,z,h),(z,z,w,h),(z+w,z,z,h),(2*z+w,z,w,h)):
            panel(d,x+a,y+b,c,e,name)
    assert assigned==set(range(31))
    sheet.save(OUT)


if __name__ == "__main__":
    write()
