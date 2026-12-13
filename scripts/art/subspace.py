"""Generate Ungravity's hidden-line lattice, emissive markings and atlas animations.
Run from the repository root with Pillow. All coordinates are in material space.
"""
from pathlib import Path
from math import cos, sin, pi
import json
from PIL import Image, ImageDraw, ImageFilter, ImageChops

ROOT = Path("src/main/resources/assets/drmd")
SIZE, S = 64, 4
N = SIZE*S

def save(path,data):
    path.parent.mkdir(parents=True,exist_ok=True)
    path.write_text(json.dumps(data,ensure_ascii=False,indent=2)+"\n")

def polygon(n,r,a=0):
    return [(32+r*cos(a+i*2*pi/n),32+r*sin(a+i*2*pi/n)) for i in range(n)]

def frame(kind,phase,aurora=False):
    bg=(2,2,10)
    lines=Image.new("RGB",(N,N))
    ink=ImageDraw.Draw(lines)
    def line(points,c,w=1):
        ink.line([(round(S*x),round(S*y)) for x,y in points],fill=c,width=max(1,round(w*S)),joint="curve")
    def loop(points,c,w=1):
        line(points+points[:1],c,w)
    def square(d,c,w=1):
        loop([(d,d),(64-d,d),(64-d,64-d),(d,64-d)],c,w)
    def dim(c,k):
        return tuple(round(v*k) for v in c)
    def bridge(p,q,c,w=1):
        for a,b in zip(p,q):line([a,b],c,w)
    def recurse(a,b,c,depth,col):
        if depth==0:return
        mid=lambda a,b:((a[0]+b[0])/2,(a[1]+b[1])/2)
        u,v,w=mid(a,b),mid(b,c),mid(c,a)
        loop([u,v,w],dim(col,.32*depth),.75)
        for tri in ((a,u,w),(b,v,u),(c,w,v)):recurse(*tri,depth-1,col)
    blue=(76,191,255)
    white=(214,255,255)
    pink=(255,51,201)
    violet=(166,80,255)
    cyan=(11,252,237)
    gold=(255,192,22)
    if aurora:
        blue=(101,252,165)
        cyan=(33,238,254)
        violet=(174,27,255)
        pink=(251,92,235)
        gold=(240,239,71)
        bg=(3,0,16)
    pal={'frame':(66,111,235),'dark':(35,54,125),'glass':(119,64,248),
         'cyan':cyan,'violet':pink,'gold':gold,'light':white,
         'energy':cyan,'vault':gold,'cache':(255,109,53)}
    c=pal[kind]
    if aurora:
        c={'frame':(25,180,155),'dark':(97,41,173),'glass':(141,72,239)}.get(kind,c)
        if kind=='frame':
            outer=polygon(4,43,pi/4)
            inner=polygon(4,7,pi/4)
            bridge(outer,inner,(15,89,108),.65)
            loop(inner,c,.8)
        if kind=='dark':
            for a in range(4):
                v=a*pi/2
                line([(32+q*cos(v),32+q*sin(v)) for q in (1,3)],violet,.8)
    # Half-beams touch on tile boundaries. Adjacent faces become a single edge.
    square(.45,c,1.5)
    if kind=='dark':
        # A faint rotating hypercube inside each membrane. Long cycle, no flashes.
        a=phase*pi/2
        outer=polygon(4,26,pi/4+a)
        inner=polygon(4,10+2*sin(4*a),pi/4-a)
        loop(outer,dim(blue,.29),.85)
        loop(inner,dim(violet,.48),1)
        bridge(outer,inner,dim(pink,.28),.85)
    if kind in ('frame','dark'):
        for i in (0,1):
            for j in (0,1):
                x,y=64*i,64*j
                dx,dy=1-i*2,1-j*2
                line([(x+6*dx,y),(x,y),(x,y+6*dy)],dim(blue,.64 if kind=='frame' else .38),1.7)
    elif kind=='glass':
        outer=polygon(4,43,pi/4)
        for index in range(5):
            inner=polygon(4,31*.70**index,pi/4+(.17+.19*sin(phase*2*pi))*(index+1))
            bridge(outer,inner,dim(blue,.54),.8)
            loop(inner,dim(violet if index%2==0 else pink,1-index*.13),1)
            outer=inner
    elif kind in ('cyan','violet'):
        # Same alignment on every face. No symbol implies a false direction under roll.
        accent=blue if kind=='cyan' else violet
        for i in range(4):
            a=i*pi/2
            points=[(32+x*cos(a)-y*sin(a),32+x*sin(a)+y*cos(a)) for x,y in ((-23,-29),(-29,-29),(-29,-23))]
            line(points,white,1.15)
            line([(32+v*cos(a),32+v*sin(a)) for v in (26,32)],accent,1.3)
        square(2.7,dim(accent,.48),.75)
    elif kind=='light':
        # Recursive triangular aperture. Three spokes rotate through a steady outer frame.
        loop(polygon(4,30,0),blue,.9)
        inner=polygon(3,24,-pi/2+phase*2*pi/3)
        loop(inner,white,1.3)
        recurse(*inner,2,cyan)
    elif kind=='gold':
        loop(polygon(4,29),dim(gold,.8),.95)
        loop(polygon(4,24),dim(pink,.55),.85)
        for a,b in zip(polygon(4,28),polygon(4,32)):line([a,b],white,2)
    else:
        ring=polygon(8,28,pi/8)
        loop(ring,dim(c,.73),1.1)
        loop(polygon(8,25,pi/8),dim(c,.55),.7)
        for p,q in zip(polygon(4,43,pi/4),polygon(4,26,pi/4)):line([p,q],c,2)
        t=phase*2*pi
        if kind=='energy':
            for side in (-1,1):
                line([(32+side*x,32+y) for x,y in ((14,-12),(18,-8),(18,8),(14,12))],blue,1.8)
            loop([(35,12),(20,35),(30,35),(28,51),(44,28),(34,28)],white,2)
            loop(polygon(4,21+.9*sin(t)),dim(c,.67),.9)
        elif kind=='vault':
            a=polygon(4,22,t/4)
            b=polygon(4,12,-t/4)
            loop(a,gold,1.75)
            loop(b,white,1.6)
            bridge(a,b,pink,1.35)
            loop(polygon(4,5),gold,2)
        elif kind=='cache':
            for v in (-8,0,8):
                line([(18,27+v),(32,35+v),(46,27+v)],white if v==0 else c,2)
            line([(18,19),(32,12),(46,19)],c,1.5)
    # Local soft falloff is baked into the atlas and costs no per-pixel shader pass.
    base=Image.new("RGB",lines.size,bg)
    for radius,factor in ((1.4,.53),(4.0,.25)):
        halo=lines.filter(ImageFilter.GaussianBlur(radius*S)).point(lambda x:int(x*factor))
        base=ImageChops.add(base,halo)
    sprite=ImageChops.add(base,lines).resize((SIZE,SIZE),Image.Resampling.LANCZOS)
    if kind in ('dark','glass'):
        r,g,b=sprite.split()
        # High-opacity edges remain legible even when multiple sheets overlap.
        low=118 if kind=='dark' else 48
        alpha=ImageChops.lighter(ImageChops.lighter(r,g),b).point(lambda v:min(255,low+2*v))
        sprite.putalpha(alpha)
    return sprite

def main(aurora=False):
    faces={k:{"texture":"#all","cullface":k} for k in ("north","south","east","west","up","down")}
    save(ROOT/"models/block/subspace_grid.json",{
        "parent":"minecraft:block/block","ambientocclusion":False,"textures":{"particle":"#all"},
        "elements":[{"from":[0,0,0],"to":[16,16,16],"shade":False,"faces":faces}]})
    for kind in ('dark','frame','glass','cyan','violet','light','gold','energy','vault','cache'):
        name='subspace_'+kind
        count={'energy':8,'vault':16,'light':12,'glass':16,'dark':16}.get(kind,1)
        membrane=kind in ("dark","glass")
        atlas=Image.new("RGBA" if membrane else "RGB",(SIZE,SIZE*count))
        for k in range(count):atlas.paste(frame(kind,k/count,aurora),(0,SIZE*k))
        target=ROOT/'textures/block'/f'{name}.png'
        atlas.save(target,optimize=True)
        if count>1:save(target.with_suffix('.png.mcmeta'),{"animation":{"frametime":10 if membrane else 6,"interpolate":True}})
        model='drmd:block/'+name
        save(ROOT/'blockstates'/f'{name}.json',{"variants":{"":{"model":model}}})
        info={"parent":"drmd:block/subspace_grid","textures":{"all":model}}
        if membrane:info["render_type"]="minecraft:translucent"
        save(ROOT/'models/block'/f'{name}.json',info)
        save(ROOT/'models/item'/f'{name}.json',{"parent":model})

if __name__=='__main__':main()
