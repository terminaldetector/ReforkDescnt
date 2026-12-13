"""Isolated offline installer preflight. No third-party code is executed or distributed."""
import json
from pathlib import Path
import subprocess
import sys
from tempfile import TemporaryDirectory
from zipfile import ZipFile


def verify(command, home, temp):
    def run(root, *args, error=None):
        before = {p: p.stat().st_mtime_ns for p in root.rglob('*')}
        result = subprocess.run(['java', '-Duser.home=' + str(home), *command, *args, root, '--offline'],
                                text=True, capture_output=True)
        if error:
            assert result.returncode == 1 and error in result.stderr, (args, result.stdout, result.stderr)
            assert {p: p.stat().st_mtime_ns for p in root.rglob('*')} == before
        else:
            assert result.returncode == 0, (result.stdout, result.stderr)
        return result.stdout

    def profile(name, loader):
        root = temp / name
        (root / 'mods').mkdir(parents=True)
        version = {'gameVersion': '1.21.1', 'forgeVersion': loader, 'mods': []}
        (root / 'TLauncherAdditional.json').write_text(json.dumps({'modpack': {'version': version}}))
        return root

    neo = profile('Neo', '21.1.219')
    filename = 'OptiFine_1.21.1_HD_U_J1.jar'
    addon = neo / 'mods' / filename
    addon.write_bytes(b'preview')
    run(neo, 'neoforge', error='OptiFine')
    run(neo, '--tlauncher', error='OptiFine')
    addon.rename(addon.with_suffix('.jar.deactivation'))
    # The launcher can inject the transformer from a library or an active TL catalog entry.
    library = neo / 'Neo.json'
    library.write_text(json.dumps({'libraries': [{'name': 'optifine:OptiFine:1.21.1_HD_U_J1'}]}))
    run(neo, '--tlauncher', error='OptiFine')
    library.unlink()
    descriptor = neo / 'TLauncherAdditional.json'
    metadata = json.loads(descriptor.read_text())
    mod = {'stateGameElement': 'ACTIVE', 'version': {'metadata': {'path': 'mods/' + filename}}}
    metadata['modpack']['version']['mods'].append(mod)
    descriptor.write_text(json.dumps(metadata))
    run(neo, '--tlauncher', error='OptiFine')

    forge = profile('Forge', '52.1.2')
    disabled = forge / 'mods' / (filename + '.deactivation')
    disabled.write_bytes(b'do not activate')
    mod['stateGameElement'] = 'NO_ACTIVE'
    metadata['modpack']['version']['forgeVersion'] = '52.1.2'
    meta = forge / 'TLauncherAdditional.json'
    meta.write_text(json.dumps(metadata))
    (forge / 'mods/OptiFineFix-1.0.jar').write_bytes(b'not OptiFine')
    assert 'OptiFine' not in run(forge, '--tlauncher')
    assert disabled.read_bytes() == b'do not activate' and json.loads(meta.read_text()) == metadata

    renamed = forge / 'mods/user-renderer.jar'
    with ZipFile(renamed, 'w') as archive:
        archive.writestr('optifine/OptiFineTransformationService.class', b'fixture')
    content = renamed.read_bytes()
    for mode in ('forge', '--tlauncher'):
        assert 'OptiFine' in run(forge, mode)
        assert renamed.read_bytes() == content
    other = forge / 'mods/embeddium-1.0.jar'
    other.write_bytes(b'other renderer')
    run(forge, '--tlauncher', error='embeddium')
    other.rename(forge / 'mods' / filename)
    run(forge, 'forge', error='несколько копий OptiFine')
    print('PASS OptiFine: Forge advisory, NeoForge refusal, competing and inactive JARs, TL libraries and catalog')


if __name__ == '__main__':
    with TemporaryDirectory() as scratch:
        verify(['-jar', sys.argv[1]], Path(sys.argv[2]) if len(sys.argv) > 2 else Path.home(), Path(scratch))
