"""Assemble a JavaFML jar. Never carry over Fabric metadata, refmaps or nested client mods."""
from pathlib import Path
from zipfile import ZipFile, ZIP_DEFLATED
import json
import sys


def package(prod, extras, resources, target, version):
    manifest = ('Manifest-Version: 1.0\r\nImplementation-Version: ' + version +
                '\r\nMixinConfigs: drmd.mixins.json\r\n\r\n')
    jarjar = {'jars': [{'identifier': {'group': 'io.github.llamalad7', 'artifact': 'mixinextras-forge'},
                        'version': {'range': '[0.4.1,)', 'artifactVersion': '0.4.1'},
                        'path': 'META-INF/jarjar/mixinextras-forge-0.4.1.jar'}]}
    mixins = json.loads((resources/'drmd.mixins.json').read_text())
    mixins.pop('refmap', None)
    mixins['minVersion'] = '0.8.7'
    mixins['client'] += ['forge.ForgeRenderMixin', 'forge.ForgeCloseMixin', 'client.CarvedFluidForgeMixin']
    with ZipFile(prod) as src, ZipFile(target, 'w', compression=ZIP_DEFLATED) as jar:
        jar.writestr('META-INF/MANIFEST.MF', manifest)
        jar.writestr('META-INF/jarjar/metadata.json', json.dumps(jarjar))
        jar.write(extras, jarjar['jars'][0]['path'])
        jar.writestr('drmd.mixins.json', json.dumps(mixins, indent=2))
        jar.write('LICENSE', 'META-INF/LICENSE-drmd')
        for file in sorted(src.namelist()):
            if not file.endswith('.class'):
                continue
            data = src.read(file)
            if b'net/fabricmc/' in data:
                raise ValueError('Fabric reference in ' + file)
            jar.writestr(file, data)
        for root in (resources, Path('src/forge/resources')):
            for file in sorted(root.rglob('*')):
                if file.is_file() and file.name not in ('fabric.mod.json', 'drmd.accesswidener', 'drmd.mixins.json'):
                    jar.write(file, file.relative_to(root).as_posix())
        for mixin in mixins['mixins'] + mixins['client']:
            jar.getinfo((mixins['package'] + '.' + mixin).replace('.', '/') + '.class')


if __name__ == '__main__':
    package(*map(Path, sys.argv[1:5]), sys.argv[5])
