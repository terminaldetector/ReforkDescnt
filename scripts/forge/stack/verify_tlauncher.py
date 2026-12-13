"""Exercise the TL MODS adapter with isolated profiles, real JARs and no network."""
import json
import os
from pathlib import Path
import subprocess
import sys
from tempfile import TemporaryDirectory
from zipfile import ZipFile


def verify(jar, home, tmp):
    with ZipFile(jar.with_suffix('.zip')) as z:
        assert b'--tlauncher' in z.read('TLauncher.cmd')
        assert z.read('Ungravity-Setup.jar') == jar.read_bytes()

    def run(*args, ok=True, answer='', user=home):
        proc = subprocess.run(['java', f'-Duser.home={user}', '-jar', jar, '--tlauncher', '--offline', *args],
                              env={**os.environ, 'APPDATA': str(tmp)}, input=answer, text=True, capture_output=True)
        assert proc.returncode == (0 if ok else 1), proc.stdout + proc.stderr

    def pack(name, build):
        root = tmp / '.minecraft/versions' / name
        root.mkdir(parents=True)
        info = {'modpack': {'version': {'gameVersion': '1.21.1', 'forgeVersion': build, 'mods': []}}}
        (root / 'TLauncherAdditional.json').write_text(json.dumps(info))
        return root

    fabric = pack('пк', '0.20.1')
    wrong = pack('Wrong', '21.1.2190')
    root = pack('Сол 15', '21.1.219')
    run()
    assert not (fabric / 'mods').exists() and not (wrong / 'mods').exists()
    assert len(list((root / 'mods').glob('*.jar'))) == 4
    meta = root / 'TLauncherAdditional.json'
    data = json.loads(meta.read_text())
    mods = data['modpack']['version']['mods']
    for mod in (root / 'mods').glob('*.jar'):
        mods.append({'stateGameElement': 'NO_ACTIVE', 'version': {'metadata': {'path': 'mods/' + mod.name}}})
        mod.rename(mod.with_suffix('.jar.deactivation'))
    other = root / 'mods/other.jar.deactivation'
    other.write_bytes(b'other')
    mods.append({'stateGameElement': 'NO_ACTIVE', 'version': {'metadata': {'path': 'mods/other.jar'}}})
    meta.write_text(json.dumps(data))
    original = meta.read_bytes()
    prefs = root / 'config/drmd.properties'
    prefs.write_text('hybridRender=false\ncubismFarView=off\nlevelSky=false\nother=keep\n')
    dh = root / 'config/DistantHorizons.toml'
    dh.write_text('[client.advanced.debugging]\nrendererMode = "DISABLED"\n')
    run(root, user=tmp / 'no-cache')
    assert any(p.read_bytes() == original for p in root.glob('.ug-backup-*/TLauncherAdditional.json'))
    states = [m['stateGameElement'] for m in json.loads(meta.read_text())['modpack']['version']['mods']]
    assert states == ['ACTIVE'] * 4 + ['NO_ACTIVE']
    assert prefs.read_text().count('=true') == 3 and 'other=keep' in prefs.read_text()
    assert '"DEFAULT"' in dh.read_text() and other.read_bytes() == b'other'
    assert len(list((root / 'mods').glob('*.jar'))) == 4
    stamps = {p: p.stat().st_mtime_ns for p in root.rglob('*')}
    run(root)
    assert stamps == {p: p.stat().st_mtime_ns for p in root.rglob('*')}
    forge = pack('A Forge', '52.1.2')
    run(ok=False)
    assert not (forge / 'mods').exists()
    run(answer='1\n')
    assert list((forge / 'mods').glob('drmd-*-forge.*.jar'))
    assert not list((forge / 'mods').glob('create-*.jar'))
    run(fabric, ok=False)
    mods[0]['stateGameElement'] = 'BLOCK'
    meta.write_text(json.dumps(data))
    run(root, ok=False)
    assert json.loads(meta.read_text()) == data
    print('PASS: discovery, selection, loader isolation, offline reactivation, backups, rendering, idempotence, blocked mods')


if __name__ == '__main__':
    with TemporaryDirectory() as scratch:
        verify(Path(sys.argv[1]), Path(sys.argv[2]) if len(sys.argv) > 2 else Path.home(), Path(scratch))
