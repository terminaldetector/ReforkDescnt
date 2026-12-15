"""Build Forge's optional cubic modules in the runtime namespace. Never package the provider."""
from pathlib import Path
from tempfile import TemporaryDirectory
from zipfile import ZIP_DEFLATED, ZipFile
import hashlib
import json
import os
import subprocess
import sys

from toolchain import fetch

LIBRARY = 'bettercubicchunks-neoforge-0.1.1+mc1.21.1.jar'
URL = 'https://mediafilez.forgecdn.net/files/9091/779/' + LIBRARY.replace('+', '%2B')
SHA = '75cfdea5ee7316c02eecbe803947a1f53254f4020115282f0c2c2f0fbe21e1ab'
# BCC 0.1.1 fills in maxConcurrentCubeGeneration on the *player's* JVM
# (half the available processors, at least one). An explicit 0 is clamped
# to one worker. A template generated on a build host must leave it absent.
CONFIG = dict(positionPacking='HUGE', verticalViewDistance=8, verticalLoadDistance=8,
              verticalGenerationLookahead=2, farGenerationThreads=0,
              generationBatchHeight=6, cubesSentPerTick=128)
MODULES = {
    'cubicLocator': ('ungravity-cubic-locator.jar', 'Automatic-Module-Name: ungravity.cubic.locator'),
    'cubicForge': ('ungravity/ungravity-cubic-platform.jar', 'MixinConfigs: bettercubicchunks.mixins.json,ungravity.cubic.mixins.json')
}


def adapters(work, root, offline):
    library = work / 'bcc.jar'
    fetch(library, URL, SHA, offline)
    cp = os.pathsep.join([str(library), *(work/'moj.cp').read_text().splitlines()])
    entries = {}
    for module, (path, manifest) in MODULES.items():
        folder = Path('src') / module
        classes = root / module
        subprocess.run(['javac', '-proc:none', '-encoding', 'UTF-8', '--release', '21', '-cp', cp,
                        '-d', classes, *sorted((folder/'java').rglob('*.java'))], check=True)
        mf = root / (module + '.mf')
        mf.write_text(manifest + '\n')
        output = root / Path(path).name
        subprocess.run(['jar', '--create', '--file', output, '--date=2026-01-01T00:00:00Z',
                        '--manifest', mf, '-C', classes, '.', '-C', folder/'resources', '.'], check=True)
        entries['mods/' + path] = output
    return entries


ENTRY = 'com.terminaldetector.ungravity.setup.ForgeInstall'


def embedded(work, offline):
    """Only our two adapters, configuration and plain Java entry point ship in the mod."""
    with TemporaryDirectory() as temp:
        root = Path(temp)
        modules = adapters(work, root, offline)
        files = {'META-INF/ungravity/' + name: file.read_bytes() for name, file in modules.items()}
        files['META-INF/ungravity/config/bettercubicchunks.json'] = (json.dumps(CONFIG, indent=2) + '\n').encode()
        files['META-INF/ungravity/provider.properties'] = f'name={LIBRARY}\nurl={URL}\nsha={SHA}\n'.encode()
        classes = root/'install'
        subprocess.run(['javac', '-proc:none', '-encoding', 'UTF-8', '--release', '21', '-d', classes,
                        Path(__file__).with_name('ForgeInstall.java')], check=True)
        for path in classes.rglob('*.class'):
            files[path.relative_to(classes).as_posix()] = path.read_bytes()
        return files


def build(work, artifact, target, offline):
    with TemporaryDirectory(dir=work) as temp:
        entries = {'mods/' + artifact.name: artifact, **adapters(work, Path(temp), offline)}
        checksums = {path: hashlib.sha256(file.read_bytes()).hexdigest() for path, file in entries.items()}
        with ZipFile(target, 'w', compression=ZIP_DEFLATED) as archive:
            for path, file in entries.items():
                archive.write(file, path)
            archive.write('FORGE.md', 'README.md')
            archive.writestr('checksums.sha256', ''.join(f'{value}  {path}\n' for path, value in checksums.items()))
            archive.writestr('templates/bettercubicchunks.json', json.dumps(CONFIG, indent=2) + '\n')
            installer = Path('scripts/forge/install-cubic.ps1').read_text()
            archive.writestr('install-cubic.ps1', installer.replace('@URL@', URL).replace('@SHA@', SHA)
                             .replace('@LIBRARY@', LIBRARY).replace('@ARTIFACT@', artifact.name))
    print(target, hashlib.sha256(target.read_bytes()).hexdigest())


if __name__ == '__main__':
    build(*map(Path, sys.argv[1:4]), sys.argv[4].lower() == 'true')
