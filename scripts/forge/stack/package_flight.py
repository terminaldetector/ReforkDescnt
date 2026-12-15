"""Offline Sol 71 NeoForge pack. Reuse verified upstream jars and preserve the bundled profile.

python3 scripts/forge/stack/package_flight.py Sol70.zip drmd-*.71.jar evidence-directory
Place Sol71-checks.md, Sol71-*.png, far-route.txt, orbit-route.txt, Sol71-Flight-local.html
and Sol71-HyRender.html in the output directory.
Requires JDK 21. Never copies a live user's configuration, database or saves.
"""
from hashlib import sha256
import json
from pathlib import Path
import subprocess
import sys
from tempfile import TemporaryDirectory
from zipfile import ZIP_DEFLATED, ZIP_STORED, ZipFile

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE.parent))
from cubic import CONFIG, LIBRARY, SHA

UPSTREAM = {
    'mods/' + LIBRARY: SHA,
    'mods/DistantHorizons-3.3.4+cubic.1-1.21.1-fabric-neoforge.jar':
        'ceb0ef913fa5114c4dda8e8eb3b68fe74b5ca24c89952e427b83cb2595b69285',
    'mods/create-1.21.1-6.0.10.jar':
        'ef87fe5709f1ba1f5b8bb20a2925b5afb4669e178fd6d8bf10c167759eefe37a',
}


def sums(files):
    return ''.join(sha256(data).hexdigest() + '  ' + name + '\n' for name, data in sorted(files.items())).encode()


def package(base, mod, report):
    target = report / 'Ungravity-Sol71-NeoForge-1.21.1-Cubism-DH-Offline.zip'
    if target.resolve() in (base.resolve(), mod.resolve()):
        raise ValueError('Input would be overwritten')
    with ZipFile(base) as z:
        files = {name: z.read(name) for name in (*UPSTREAM, 'LICENSE_bettercubicchunks.txt', 'config/drmd.properties')}
    for name, expected in UPSTREAM.items():
        if sha256(files[name]).hexdigest() != expected:
            raise ValueError('Wrong upstream binary ' + name)
    with ZipFile(mod) as jar:
        if jar.testzip() or b'neoforge.71' not in jar.read('META-INF/MANIFEST.MF'):
            raise ValueError('Expected the Sol 71 NeoForge build')
        for name in ('HybridMesh', 'GroundRelief', 'SurfaceMaterials', 'TerrainSculpt',
                     'TerrainReach', 'HybridCellRaster$Surface', 'SculptBrush'):
            jar.getinfo('com/terminaldetector/drmd/world/geometry/' + name + '.class')
        for tag in ('sculptable', 'direct_voxel'):
            if not json.loads(jar.read('data/drmd/tags/block/hybrid/' + tag + '.json'))['values']:
                raise ValueError('Empty material profile ' + tag)
        mixins = json.loads(jar.read('drmd.mixins.json'))
        for hook in ('client.HyRenderSeamMixin', 'NativeCubeScratchHeightMixin',
                     'CubicSpawnWindowMixin', 'CubicUnloadMixin', 'CubicUnloadWriteMixin', 'CubicDhFlowMixin', 'NativeCubeOrderMixin', 'NativeCubeSendMixin',
                     'client.CubicDhLevelStartupMixin', 'client.CubicDhTerrainPassMixin',
                     'CubicDhGenerationQueueMixin', 'client.CubicDhCoverageMixin',
                     'client.CubicDhRetrievalQueueMixin'):
            if hook not in mixins['mixins'] + mixins['client']:
                raise ValueError(hook)
            jar.getinfo((mixins['package'] + '.' + hook).replace('.', '/') + '.class')
    if b'voxelDirect=' not in files['config/drmd.properties']:
        files['config/drmd.properties'] = files['config/drmd.properties'].rstrip() + b'\nvoxelDirect=auto\n'
    files['mods/' + mod.name] = mod.read_bytes()
    profile = HERE / 'flight'
    files['config/bettercubicchunks.json'] = (json.dumps(CONFIG, indent=2) + '\n').encode()
    files['config/DistantHorizons.toml'] = (profile / 'DistantHorizons.toml').read_bytes()
    files['README-RU.txt'] = (profile / 'README-RU.txt').read_text().replace('\n', '\r\n').encode('utf-8-sig')
    files['Stream.cmd'] = (profile / 'Stream.cmd').read_text().replace('\n', '\r\n').encode('ascii')
    source = profile / 'FlightProfile.java'
    files['flight/' + source.name] = source.read_bytes()
    with TemporaryDirectory() as tmp:
        subprocess.run(['javac', '-proc:none', '--release', '21', '-encoding', 'UTF-8', '-d', tmp, source], check=True)
        files['flight/FlightProfile.class'] = (Path(tmp) / 'FlightProfile.class').read_bytes()
    for sol in (66, 67, 68, 69, 70, 71):
        note = Path(f'SOL{sol}_OPEN_POOL.md')
        files[note.name] = note.read_bytes()
    files['checks/Sol71-checks.md'] = (report / 'Sol71-checks.md').read_bytes()
    files['Sol71-Flight.html'] = (report / 'Sol71-Flight-local.html').read_bytes()
    files['checks/dh_coverage.py'] = (HERE.parent / 'dh_coverage.py').read_bytes()
    for route in ('far-route.txt', 'orbit-route.txt'):
        files['checks/' + route] = (report / route).read_bytes()
    for shot in sorted(report.glob('Sol71-*.png')):
        files['screenshots/' + shot.name] = shot.read_bytes()
    viewer = report / 'Sol71-HyRender.html'
    files['checks/' + viewer.name] = viewer.read_bytes()
    files['SHA256SUMS.txt'] = sums(files)
    with ZipFile(target, 'w', compression=ZIP_DEFLATED) as pack:
        for name, data in files.items():
            pack.writestr(name, data, compress_type=ZIP_STORED if name.endswith(('.png', '.jar')) else ZIP_DEFLATED)
    with ZipFile(target) as pack:
        for name, expected in files.items():
            if pack.read(name) != expected:
                raise ValueError(name)
    digest = sums({p.name: p.read_bytes() for p in [target, mod]})
    (report / 'Sol71-SHA256.txt').write_bytes(digest)
    print(digest.decode(), end='')


if __name__ == '__main__':
    package(*map(Path, sys.argv[1:]))
