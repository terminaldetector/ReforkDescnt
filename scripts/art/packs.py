"""Build two optional Sol resource packs from the same vector masters as the default resources."""
import argparse
import json
from pathlib import Path
import tempfile
from zipfile import ZipFile, ZIP_DEFLATED
from PIL import Image
import architecture
import subspace

def pack(output,name,description,root,icon):
    with ZipFile(output/('Ungravity-Sol-1.21.1-build21-'+name+'.zip'),'w',ZIP_DEFLATED) as z:
        z.writestr('pack.mcmeta',json.dumps({"pack":{"pack_format":34,"description":description}},ensure_ascii=False))
        z.writestr('pack.png',icon.read_bytes())
        for f in sorted(root.rglob('*')):
            if f.is_file():z.write(f,'assets/drmd/'+f.relative_to(root).as_posix())

def main(output):
    output.mkdir(parents=True,exist_ok=True)
    with tempfile.TemporaryDirectory() as tmp:
        root=Path(tmp)/'brass'
        original=architecture.DEST
        dest=root/'textures/block'
        dest.mkdir(parents=True)
        architecture.DEST=dest
        architecture.STEEL='#bd8a59'
        architecture.HULL='#99552b'
        architecture.LIGHT='#ffe0a1'
        architecture.DARK='#49272a'
        architecture.INK='#110d1b'
        architecture.SLATE='#291926'
        architecture.bevel.__defaults__=(architecture.LIGHT,architecture.SLATE)
        architecture.generate()
        for sprite in dest.glob("*.png"):
            sheet=Image.open(sprite)
            if sheet.height==sheet.width:continue
            anim=sprite.with_suffix('.png.mcmeta')
            if not anim.exists():anim.write_bytes((original/anim.name).read_bytes())
        pack(output,'Brass','Ungravity · Латунь / Brass · Babel, станции и терминалы',root,dest/'ship_control_core.png')
        subspace.ROOT=Path(tmp)/'aurora'
        (subspace.ROOT/'textures/block').mkdir(parents=True)
        subspace.main(aurora=True)
        pack(output,'Aurora','Ungravity · Полярное сияние / Aurora · Подпространство',subspace.ROOT,
             subspace.ROOT/'textures/block/subspace_glass.png')

if __name__=='__main__':
    parser=argparse.ArgumentParser()
    parser.add_argument('output',type=Path)
    main(parser.parse_args().output)
