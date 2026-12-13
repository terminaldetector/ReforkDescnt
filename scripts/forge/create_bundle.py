"""Prepare a fresh NeoForge profile. Licensed dependencies are obtained from the publishers."""
from pathlib import Path
from zipfile import ZipFile, ZIP_DEFLATED
import hashlib
import json
import sys
import cubic
import neoforge


def bundle(artifact, target):
    jar = artifact.read_bytes()
    template = (json.dumps(cubic.CONFIG, indent=2)+'\n').encode()
    files = {'mods/'+artifact.name: jar, 'templates/bettercubicchunks.json': template}
    checks = ''.join(hashlib.sha256(data).hexdigest()+'  '+name+'\n' for name, data in files.items())
    installer = Path('scripts/forge/install-create.ps1').read_text()
    for token, value in {'CREATE_URL': neoforge.CREATE_URL, 'CREATE_SHA': neoforge.CREATE,
                         'CUBIC_URL': cubic.URL, 'CUBIC_SHA': cubic.SHA,
                         'CUBIC_NAME': cubic.LIBRARY, 'ARTIFACT': artifact.name}.items():
        installer = installer.replace('@'+token+'@', value)
    with ZipFile(target, 'w', compression=ZIP_DEFLATED) as out:
        for name, data in files.items():
            out.writestr(name, data)
        out.writestr('checksums.sha256', checks)
        out.writestr('install-create.ps1', installer)
        out.write('FORGE.md', 'README.md')


if __name__ == '__main__':
    bundle(Path(sys.argv[1]), Path(sys.argv[2]))
