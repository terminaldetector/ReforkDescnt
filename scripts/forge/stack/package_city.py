"""Assemble the offline Sol 73.5 NeoForge client from the verified Sol 71 pack.
Usage: python3 scripts/forge/stack/package_city.py <Sol71.zip> <mod.jar> <evidence_dir>
Run at the repository root. Never read saves, live mod folders or user preferences.
"""
from hashlib import sha256
from pathlib import Path
import re
import sys
from zipfile import ZipFile, ZIP_DEFLATED, ZIP_STORED

from package_flight import UPSTREAM, sums

BASE_SHA256 = 'fb27f1ab17c40a79cc42377452af5b6568875f257cea0cead8d57623948d1470'
HERE = Path(__file__).resolve().parent
PREFIX = 'com/terminaldetector/drmd/'


def package(base, jar, evidence):
    if sha256(base.read_bytes()).hexdigest() != BASE_SHA256:
        raise ValueError('Expected the released Sol 71 offline profile')
    with ZipFile(base) as z:
        # Retain the matching Orbit configurator and preceding measurement records.
        files = {n: z.read(n) for n in z.namelist()
                 if not n.startswith('mods/drmd-') and n != 'SHA256SUMS.txt'}
    for name, digest in UPSTREAM.items():
        if sha256(files[name]).hexdigest() != digest:
            raise ValueError(name)
    with ZipFile(jar) as mod:
        if mod.testzip() or b'neoforge.73.5' not in mod.read('META-INF/MANIFEST.MF'):
            raise ValueError('Expected Sol 73.5')
        for cls in ['world/level/TechCity', 'world/level/TechCityPalette', 'world/level/TechCityCommand',
                    'world/level/PolarIce', 'world/orbit/CitadelPier', 'world/mega/SkyUfoMothership',
                    'world/contraption/boarding/DynamicBodyAttachment', 'ai/TripodNavigation',
                    'client/cloud/RegionalCloudShader', 'client/sky/RegionalCloudRenderer',
                    'client/sky/MeridianView', 'client/sky/CubismRelief', 'client/planet/DhAirPerspective',
                    'world/atmosphere/PlanetCirculation']:
            mod.getinfo(PREFIX + cls + '.class')
        for shader in ('regional_clouds','meridian','dh_air','horizon_world','cubism_planet'):
            for ext in ('vsh', 'fsh', 'json'):
                name = f'assets/drmd/shaders/core/{shader}.{ext}'
                if mod.read(name) != (Path('src/main/resources') / name).read_bytes():
                    raise ValueError('Stale shader ' + name)
        mixin = mod.read(PREFIX + 'mixin/client/CubicDhCloudOptionsMixin.class')
        if b'MinecraftClientWrapper_neoforge' not in mixin:
            raise ValueError('Missing DH client hook')
        if b'CloudDepth' not in mod.read(PREFIX + 'client/planet/DhAirPerspective.class'):
            raise ValueError('Missing cloud depth projection')
        if b'Coast' not in mod.read(PREFIX + 'client/cloud/RegionalCloudShader.class'):
            raise ValueError('Missing depth correction for landmarks')
        for landmark in ('CubismStationView', 'MeridianView'):
            if b'beforeClouds' not in mod.read(PREFIX + 'client/sky/' + landmark + '.class'):
                raise ValueError('Missing flyover ordering for ' + landmark)
        mod.getinfo('META-INF/LICENSE-Stormcell')
    files['mods/' + jar.name] = jar.read_bytes()
    # The second DH fade pass replaces high-altitude landmark pixels with
    # terrain after they have already been composited through the cloud layer.
    dh = 'config/DistantHorizons.toml'
    quality = b'[client.advanced.graphics.quality]'
    if files[dh].count(quality) != 1 or b'vanillaFadeMode' in files[dh]:
        raise ValueError('Unexpected DH profile layout')
    files[dh] = files[dh].replace(quality, quality + b'\n    vanillaFadeMode = "NONE"')
    props = files['config/drmd.properties'].rstrip()
    files['config/drmd.properties'] = props + b'\naltitudeClouds=true\n'
    files['README-RU.txt'] = (HERE / 'flight' / 'README-CITY-RU.txt').read_text().replace('\n','\r\n').encode('utf-8-sig')
    files['SOL73_OPEN_POOL.md'] = Path('SOL73_OPEN_POOL.md').read_bytes()
    for f in ('Sol73-Atlas.html', 'Sol73-checks.md'):
        files[f] = (evidence / f).read_bytes()
    for image in sorted(evidence.glob('Sol7[23]-*.png')):
        files['screenshots/' + image.name] = image.read_bytes()
    files['Sol73-Weather.html'] = (HERE / 'flight' / 'weather.html').read_bytes()
    for image in re.findall(rb'screenshots/[a-zA-Z0-9.-]+[.]png', files['Sol73-Weather.html']):
        if image.decode() not in files:
            raise ValueError('Missing comparison image ' + image.decode())
    files['SHA256SUMS.txt'] = sums(files)
    out = evidence / 'Ungravity-Sol73.5-NeoForge-1.21.1-Weather-Offline.zip'
    with ZipFile(out, 'w', compression=ZIP_DEFLATED) as z:
        for name, raw in files.items():
            z.writestr(name, raw, compress_type=ZIP_STORED if name.endswith(('.jar', '.png')) else ZIP_DEFLATED)
    with ZipFile(out) as z:
        for name, raw in files.items():
            if z.read(name) != raw:
                raise ValueError(name)
    digest = sums({x.name: x.read_bytes() for x in (out, jar)})
    (evidence/'Sol73-SHA256.txt').write_bytes(digest)
    print(digest.decode(), end='')


if __name__ == '__main__':
    package(*map(Path, sys.argv[1:]))
