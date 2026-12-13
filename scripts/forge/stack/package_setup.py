"""Build a standalone Java installer using the exact mod binaries in the two release bundles."""
from pathlib import Path
from tempfile import TemporaryDirectory
from zipfile import ZipFile, ZIP_DEFLATED, ZipInfo
from hashlib import sha256
import json
import subprocess
import sys

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import cubic
import neoforge
sys.path.insert(0, str(Path(__file__).resolve().parents[2]))
from package_cubic_stack import STACK

def package(forge, neo, target, gson):
    files = {}
    rows = []
    for kind, source in [('forge', forge), ('neoforge', neo)]:
        with ZipFile(source) as bundle:
            checked = {}
            for line in bundle.read('checksums.sha256').decode().splitlines():
                digest, name = line.split('  ', 1)
                data = bundle.read(name)
                if sha256(data).hexdigest() != digest:
                    raise ValueError(name)
                checked[name] = data
            template = bundle.read("templates/bettercubicchunks.json")
            if json.loads(template) != cubic.CONFIG:
                raise ValueError("Unexpected packing configuration")
            checked["templates/bettercubicchunks.json"] = template
            base = [name for name in checked if name.startswith('mods/drmd-') and name.endswith('.jar')]
            if len(base) != 1 or '-'+kind+'.' not in base[0]:
                raise ValueError(f'Unexpected main JAR in {source}')
            expected = {base[0], 'templates/bettercubicchunks.json'}
            if kind == 'forge':
                expected.update('mods/'+pair[0] for pair in cubic.MODULES.values())
            if set(checked) != expected:
                raise ValueError(f'Unexpected payload in {source}')
            for name in sorted(checked):
                data = checked[name]
                path = name.replace('templates/', 'config/')
                if path.startswith('config/'):
                    if kind == 'neoforge':
                        if data != files['stack/'+path]:
                            raise ValueError('Cubic templates disagree')
                        continue
                    group = 'both'
                else:
                    group = kind
                files['stack/'+path] = data
                rows.append((group, path, sha256(data).hexdigest(), '-'))
    rows.extend([('forge', 'mods/ungravity/'+cubic.LIBRARY, cubic.SHA, cubic.URL),
                 ('neoforge', 'mods/'+cubic.LIBRARY, cubic.SHA, cubic.URL),
                 ('neoforge', 'mods/'+neoforge.CREATE_URL.rsplit('/',1)[1], neoforge.CREATE, neoforge.CREATE_URL)])
    _, _, name, url, digest = next(item for item in STACK if item[0]=='distanthorizons')
    rows.append(('dh', 'mods/'+name, digest, url))
    files['stack/index.tsv'] = ''.join('\t'.join(row)+'\n' for row in rows).encode()
    files['META-INF/MANIFEST.MF'] = b'Manifest-Version: 1.0\r\nMain-Class: UngravitySetup\r\n\r\n'
    if sha256(gson.read_bytes()).hexdigest() != '4241c14a7727c34feea6507ec801318a3d4a90f070e4525681079fb94ee4c593':
        raise ValueError('Expected Gson 2.10.1 from Minecraft 1.21.1')
    with ZipFile(gson) as lib:
        for name in lib.namelist():
            if name.startswith('com/google/gson/') and name.endswith('.class'):
                files[name] = lib.read(name)
    files['META-INF/gson-LICENSE.txt'] = Path(__file__).with_name('Apache-2.0.txt').read_bytes()
    files['META-INF/gson-NOTICE.txt'] = b'Gson 2.10.1 - Copyright Google Inc. - https://github.com/google/gson\n'
    with TemporaryDirectory() as classes:
        subprocess.run(['javac', '--release','21','-encoding','UTF-8','-d',classes,
                        '-cp', gson, *sorted(Path(__file__).parent.glob('*.java'))],check=True)
        for f in Path(classes).glob('*.class'):
            files[f.name] = f.read_bytes()
    target.parent.mkdir(parents=True, exist_ok=True)
    with ZipFile(target,'w') as jar:
        for name,data in sorted(files.items()):
            info = ZipInfo(name, (2026,1,1,0,0,0))
            jar.writestr(info,data,compress_type=ZIP_DEFLATED,compresslevel=7)
    archive = target.with_suffix('.zip')
    with ZipFile(archive, 'w') as result:
        result.writestr(ZipInfo('Ungravity-Setup.jar'), target.read_bytes())
        for name, encoding in [('README.txt', 'utf-8-sig'), ('Install.cmd', 'ascii'), ('TLauncher.cmd', 'ascii')]:
            text = Path(__file__).with_name(name).read_text(encoding='utf-8')
            result.writestr(ZipInfo(name), text.replace('\n', '\r\n').encode(encoding))
    for path in [target, archive]:
        print(path, sha256(path.read_bytes()).hexdigest())

if __name__ == '__main__':
    package(*map(Path,sys.argv[1:]))
