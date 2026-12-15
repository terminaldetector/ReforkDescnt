"""Build the reactor kit's block models, sprite strips and entity UV sheet.

Run with Python 3 and Pillow. All dimensions here are in sixteenths of a block.
"""
import json
import math
from pathlib import Path

from PIL import Image, ImageDraw

ASSETS = Path(__file__).resolve().parents[2] / "src/main/resources/assets/drmd"
SPRITES = ASSETS / "textures/block/reactor"
STAGES = ("pilot", "drive", "station", "breach", "spent")
PALETTES = (
    ("#ac3813", "#fc7718", "#ffc335", "#fff3a2"),
    ("#096895", "#0fcce5", "#71f7fd", "#cfffff"),
    ("#45209a", "#8950fc", "#e07bff", "#ffe2ff"),
    ("#860625", "#ff253c", "#ff6339", "#ffcb7b"),
    ("#151523", "#2a2630", "#4b4041", "#7a5f56"),
)
INK, RIM, STEEL = "#0b101a", "#cae7eb", "#536783"
# The order is the UV layout of a 4x4 sheet.
TILES = ("gunmetal", "alloy", "brass", "ceramic", "radiator", "caution", "winding", "seal",
         "flange", "hatch", "socket", "index", "rib", "tarnish", "vent", "bracket")


def bevel(d, bounds, fill, hi, lo):
    x, y, u, v = bounds
    d.rectangle(bounds, fill)
    d.line([(x, v), (x, y), (u, y)], hi)
    d.line([(u, y), (u, v), (x, v)], lo)


def octagon(d, x, y, r, color):
    a = max(1, round(.43*r))
    d.polygon([(x+u, y+v) for u, v in ((a,-r),(r,-a),(r,a),(a,r),
                                        (-a,r),(-r,a),(-r,-a),(-a,-r))], color)


def plating():
    atlas = Image.new("RGB", (128, 128), INK)
    for i, tile in enumerate(TILES):
        face = Image.new("RGB", (32, 32), INK)
        d = ImageDraw.Draw(face)
        base, light, dark = (
            ("#34465c", "#869caf", "#1b283b"), ("#708699", RIM, "#384962"),
            ("#c3612e", "#ffca6b", "#703124"), ("#c0d6de", "#fffde0", "#6b8592")
        )[i%4]
        bevel(d, (0,0,31,31), dark, light, INK)
        bevel(d, (2,2,29,29), base, light, INK)
        if tile in ("radiator", "winding", "vent"):
            if tile == "vent":
                base, light, dark = "#283848", "#5d7a92", "#0d1728"
            for v in range(2,30,4):
                bevel(d,(1,v,30,v+3),base,light,INK)
                d.line((4,v+2,27,v+2),dark)
                d.line((9,v,13,v),"#ffedb6" if tile=="winding" else RIM)
        elif tile in ("hatch", "flange", "socket", "seal"):
            for size, color in ((14,INK),(13,light),(12,base),(11,dark),(9,INK),(7,STEEL),
                                (6,"#1c293d"),(4,INK),(3,"#ef9c4b")):
                octagon(d,16,16,size,color)
            for u,v in ((16,5),(16,27),(5,16),(27,16)):
                d.rectangle((u-1,v-1,u+1,v+1), INK)
                d.point((u,v),RIM)
        elif tile in ("caution", "tarnish"):
            d.rectangle((2,3,29,28),INK)
            for x in range(3,29):
                for y in range(4,28):
                    if (x+y//3)%10 < 5:
                        d.point((x,y), "#f0a731" if tile=="caution" else "#ae5036")
        elif tile in ("rib", "index", "bracket"):
            bevel(d,(7,1,24,30),dark,INK,light)
            bevel(d,(9,3,22,28),base,light,INK)
            for y in (5,22):
                d.polygon([(11,y),(16,y+3),(20,y),(20,y+2),(16,y+5),(11,y+2)],INK)
        else:
            d.line((3,22,28,22), dark)
            d.line((3,23,28,23), light)
            for x in (8,12,16):
                d.line((x,18,x+2,15),dark,2)
        if tile not in ("radiator","winding","vent"):
            for x in (4,27):
                for y in (4,27):
                    d.rectangle((x-1,y-1,x+1,y+1), INK)
                    d.line((x-1,y-1,x,y-1), RIM)
                    d.point((x,y),STEEL)
        atlas.paste(face, (i%4*32,i//4*32))
    atlas.save(SPRITES / "plating.png")


def plasma(stage):
    """Two counter-moving arcs, hot centre and vertical diagnostic strips share one sprite."""
    name = STAGES[stage]
    dim, mid, hot, white = PALETTES[stage]
    frames = 1 if name == "spent" else 16
    sheet = Image.new("RGB",(32,32*frames),dim)
    for f in range(frames):
        tile = Image.new("RGB",(32,32),dim)
        d = ImageDraw.Draw(tile)
        t = f*math.tau/frames
        for y in range(32):
            for x in range(32):
                u, v = x-15.5, y-15.5
                r, a = math.hypot(u,v), math.atan2(v,u)
                wave = math.cos(3*a+2*t+.3*r)
                power = 1-.065*r + .16*wave + .07*math.sin(t)
                color = white if power>.69 else hot if power>.44 else mid if power>.18 else dim
                d.point((x,y),color)
        for i in range(3):
            a = 120*i+f*360//frames
            d.arc((2,2,29,29),a,a+80,hot,2)
            d.arc((1,1,30,30),a+34,a+46,white,2)
            d.arc((5,5,26,26),-a,60-a,white,1)
        # The aperture gains one bar as each tier comes on line.
        if stage < 3:
            for j in range(stage+1):
                x = 15 + 5*j - 2*stage
                d.rectangle((x-1,25,x+2,30),dim)
                d.rectangle((x,26,x+1,30),white)
        # The alarm has one long split across the plasma, visible without colour.
        if stage >= 3:
            d.line([(6,0),(15,9),(11,12),(21,19),(17,23),(23,31)],INK,3)
            d.line([(14,11),(20,9),(24,3)],INK,2)
        d.rectangle((0,0,31,31),outline=mid)
        sheet.paste(tile,(0,f*32))
    sheet.save(SPRITES / (name+".png"))
    if frames > 1:
        (SPRITES/(name+".png.mcmeta")).write_text(json.dumps(
            {"animation": {"frametime": (3,2,2,1)[stage], "interpolate": True}})+"\n")


def texture(material):
    if material in TILES:
        i = TILES.index(material)
        x, y = i%4*4, i//4*4
        return {"texture":"#metal", "uv":[x,y,x+4,y+4]}
    return {"texture":"#plasma", "uv":[0,0,16,16] if material in ("plasma","char") else [6,1,10,15]}


def box(lo, hi, sides, cap=None, rotate=None, omit=()):
    faces = {f:texture(cap if cap and f in ("up","down") else sides)
             for f in ("north","south","west","east","up","down") if f not in omit}
    part = {"from":lo, "to":hi, "faces":faces}
    if rotate:
        axis, angle = rotate
        part["rotation"] = {"origin":[(a+b)*.5 for a,b in zip(lo,hi)],"axis":axis,"angle":angle}
    if sides in ("plasma","strip"):
        part["shade"] = False
        part["forge_data"] = {"block_light":15, "sky_light":15, "ambient_occlusion":False}
    return part


def slab(y, h, r, side, top=None, **kwargs):
    return box([8-r,y,8-r],[8+r,y+h,8+r],side,top,**kwargs)


def post(x,z,y,h,w,side,cap=None,**kwargs):
    return box([x-w,y,z-w],[x+w,y+h,z+w],side,cap,**kwargs)


def corners(inset):
    for x in (inset,16-inset):
        for z in (inset,16-inset):
            yield x,z


def core(spent=False, unstable=False):
    parts = []
    for y in (.25,14):
        parts.append(slab(y,1.75,7.5,"radiator" if unstable else "alloy","hatch"))
    for y in (0,15.75):
        parts.append(slab(y,.25,1.8,"char" if spent else "plasma",rotate=("y",45)))
    for y in (2,12.75):
        parts.append(slab(y,1.25,5.25,"tarnish" if unstable else "winding","socket",rotate=("y",45)))
    for y in (3.25,12.25):
        parts.append(slab(y,.5,3.5,"strip" if not spent else "vent"))
    for x,z in corners(2.25):
        parts.append(post(x,z,2,12,.93,"bracket" if unstable else "rib",rotate=("y",45)))
        for y in (1.5,11.5):
            parts.append(post(x,z,y,3,1.68,"caution" if unstable else "brass","flange"))
        # Inset high-voltage rails along the inner edges of each support.
        x, z = (3.35 if x<8 else 12.65), (3.35 if z<8 else 12.65)
        parts.append(post(x,z,4.15,7.7,.38,"strip" if not spent else "vent"))
    if spent:
        parts.extend([slab(3.75,1.5,3,"vent","socket"),slab(10.85,1.4,2.5,"gunmetal"),
                      post(7,8,5.1,2.6,1.1,"tarnish",rotate=("z",22.5)),
                      post(9,7.5,9,2,1,"vent",rotate=("x",-22.5))])
    else:
        # Four facets leave the bright centre visible from every horizontal face.
        for depth in (4.9,10.25):
            parts.append(box([5,5,depth],[11,11,depth+.85],"plasma",rotate=("z",45)))
            parts.append(box([depth,5,5],[depth+.85,11,11],"plasma",rotate=("x",45)))
        parts.append(slab(3.5,9,1.5,"strip"))
    return parts


def coil():
    parts = [slab(0,1.5,7,"gunmetal","flange"),slab(14.5,1.5,7,"gunmetal","flange"),
             slab(1.5,13,4.5,"strip")]
    for y in (2.25,5.5,8.75,12):
        parts.extend([slab(y,1.75,6.35,"winding","brass"),
                      slab(y+.15,1.45,5.55,"brass","winding",rotate=("y",45))])
    for x,z in corners(1.6):
        parts.append(post(x,z,1.5,13,.75,"rib"))
    return parts


def stabilizer():
    parts = [slab(0,2,7.5,"alloy","seal"),slab(14,2,7.5,"alloy","seal"),
             slab(2,12,3,"strip"),slab(6.625,2.75,4.25,"winding","gunmetal",rotate=("y",45))]
    for x,z in corners(3.4):
        parts.append(post(x,z,1.5,13,1.6,"ceramic","flange",rotate=("y",45)))
        for y in (2,11.25):
            parts.append(post(x,z,y,2.75,2.25,"radiator","gunmetal"))
    for x,z in ((8,2.5),(8,13.5),(2.5,8),(13.5,8)):
        parts.append(post(x,z,3.25,9.5,.6,"strip",rotate=("y",45)))
    return parts


def emitter():
    parts = [slab(2,12,5,"gunmetal"), slab(0,2,7,"caution","socket"),slab(14,2,7,"caution","socket")]
    for x,z in corners(2.35):
        parts.append(post(x,z,2,12,1.1,"rib",rotate=("y",45)))
    for axis in ("x","z"):
        for near in (False,True):
            for depth, width, radius, material in ((2,1.5,3.88,"alloy"),(1,1,3.12,"brass"),(0,1,2.4,"plasma")):
                lo,hi = [8-radius]*3,[8+radius]*3
                idx = 0 if axis=="x" else 2
                lo[idx] = depth if near else 16-depth-width
                hi[idx] = lo[idx]+width
                parts.append(box(lo,hi,material,rotate=(axis,45)))
    return parts


def model(name, parts, glow):
    # Keep adjacent quads together on one line in these generated resources.
    data = {"parent":"minecraft:block/block", "ambientocclusion":False,
            "display":{"gui":{"rotation":[16,214,0],"translation":[0,0,0],"scale":[.69]*3}},
            "textures":{"particle":"drmd:block/reactor/plating", "metal":"drmd:block/reactor/plating",
                        "plasma":"drmd:block/reactor/"+glow}}
    rows = [json.dumps(part,separators=(",",":")) for part in parts]
    (ASSETS/f"models/block/{name}.json").write_text(
        json.dumps(data,indent=2)[:-2]+',\n  "elements": [\n    '+',\n    '.join(rows)+'\n  ]\n}\n')


def write(path,data):
    (ASSETS/(path+".json")).write_text(json.dumps(data,indent=2)+"\n")


def blocks():
    model("reactor_core", core(), "pilot")
    model("reactor_core_spent", core(spent=True), "spent")
    model("unstable_reactor", core(unstable=True), "breach")
    model("reactor_coil", coil(), "pilot")
    model("reactor_stabilizer", stabilizer(), "drive")
    model("reactor_emitter", emitter(), "station")
    variants = {}
    for i, key in enumerate(STAGES):
        model_name = "reactor_core"+("_"+key if i else "")
        variants["stage="+str(i)] = {"model":"drmd:block/"+model_name}
        if 0 < i < 4:
            write("models/block/"+model_name,{"parent":"drmd:block/reactor_core",
                  "textures":{"plasma":"drmd:block/reactor/"+key}})
    write("blockstates/reactor_core",{"variants":variants})
    for name in ("reactor_core","reactor_coil","reactor_stabilizer","reactor_emitter"):
        path = "drmd:block/"+name
        if name!="reactor_core":
            write("blockstates/"+name,{"variants":{"":{"model":path}}})
        write("models/item/"+name,{"parent":path})


def dynamo():
    """Standard ModelPart UV unwraps. Monochrome elements receive their phase tint in game."""
    sheet = Image.new("RGB",(128,128),INK)
    d = ImageDraw.Draw(sheet)

    def part(x,y,w,h,z,surface):
        for u,v,a,b in ((z,0,w,z),(z+w,0,w,z),(0,z,z,h),(z,z,w,h),(z+w,z,z,h),(2*z+w,z,w,h)):
            l,t,r,b = x+u,y+v,x+u+a-1,y+v+b-1
            if surface=="plasma":
                cx,cy = l+a//2,t+a//2
                d.rectangle((l,t,r,b),"#78829f")
                octagon(d,cx,cy,5,"#eeffff")
                octagon(d,cx,cy,4,"#b1bad4")
                octagon(d,cx,cy,3,"#ffffff")
                d.line((l,t,r,b),"#e6f6ff")
                d.line((r,t,l,b),"#e6f6ff")
                continue
            if surface=="light":
                d.rectangle((l,t,r,b),"#f7feff")
                if a>2 and b-t>1:
                    d.line((l,b,r,b),"#a7bdd3")
                continue
            base,light,dark = {"armour":("#526782",RIM,"#192234"),"copper":("#d5723d","#ffda8c","#703125"),
                               "ceramic":("#bdd0d7","#f9ffff","#6d8192"),"vent":("#273246","#708ca2",INK)}[surface]
            bevel(d,(l,t,r,b),base,light,dark)
            if surface=="vent":
                for j in range(t+2,b,2):
                    d.line((l+1,j,r-1,j),dark)
            if surface=="copper":
                for i in range(l+2,r-1,3):
                    d.line((i,t+1,i,b-1),dark)
            if a>=5 and b-t>=4:
                for i in (l+1,r-1):
                    d.point((i,t+1),INK)
                    d.point((i,b-1),INK)
            if a>=10 and b-t>=9:
                octagon(d,(l+r)//2,(t+b)//2,4,dark)
                octagon(d,(l+r)//2,(t+b)//2,3,light)
                octagon(d,(l+r)//2,(t+b)//2,2,INK)

    part(0,0,12,12,12,"plasma")
    part(48,0,3,24,3,"light")
    part(64,0,8,2,8,"light")
    part(0,32,15,4,15,"armour")
    part(0,52,11,2,11,"copper")
    part(64,12,7,3,8,"vent")
    part(96,0,6,8,5,"ceramic")
    part(96,14,4,10,4,"vent")
    part(112,14,2,7,1,"light")
    part(64,32,4,3,10,"armour")
    part(64,48,7,2,2,"armour")
    part(86,48,6,1,1,"light")
    part(64,55,6,5,4,"copper")
    part(85,55,4,2,1,"light")
    part(96,55,5,3,4,"ceramic")
    part(0,68,6,3,6,"vent")
    sheet.save(ASSETS/"textures/entity/reactor_dynamo.png")


if __name__ == "__main__":
    SPRITES.mkdir(exist_ok=True)
    plating()
    dynamo()
    for stage in range(len(STAGES)):
        plasma(stage)
    blocks()
