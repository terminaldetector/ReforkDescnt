"""Assemble a JavaFML jar. Never carry over Fabric metadata, refmaps or nested client mods."""
from pathlib import Path
from zipfile import ZipFile, ZIP_DEFLATED
import json
import sys
import cubic


def package(prod, extras, resources, target, version, offline=False):
    components = cubic.embedded(prod.parent, offline)
    manifest = ('Manifest-Version: 1.0\r\nMain-Class: ' + cubic.ENTRY + '\r\nImplementation-Version: ' + version +
                '\r\nMixinConfigs: drmd.mixins.json\r\n\r\n')
    jarjar = {'jars': [{'identifier': {'group': 'io.github.llamalad7', 'artifact': 'mixinextras-forge'},
                        'version': {'range': '[0.4.1,)', 'artifactVersion': '0.4.1'},
                        'path': 'META-INF/jarjar/mixinextras-forge-0.4.1.jar'}]}
    mixins = json.loads((resources/'drmd.mixins.json').read_text())
    # Only the Forge client has these 52.1.2 hooks, including its integrated server.
    mixins['client'].append('forge.ForgeNeighborOrderMixin')
    mixins['client'].append('forge.ForgeQuickPlayMixin')
    with ZipFile(prod) as src, ZipFile(target, 'w', compression=ZIP_DEFLATED) as jar:
        jar.writestr('META-INF/MANIFEST.MF', manifest)
        for name, data in components.items():
            jar.writestr(name, data)
        jar.writestr('META-INF/jarjar/metadata.json', json.dumps(jarjar))
        jar.write(extras, jarjar['jars'][0]['path'])
        jar.writestr('drmd.mixins.json', json.dumps(mixins, indent=2))
        jar.write('LICENSE', 'META-INF/LICENSE-drmd')
        for file in sorted(src.namelist()):
            if not file.endswith('.class'):
                continue
            data = src.read(file)
            if any(prefix in data for prefix in (b'net/fabricmc/', b'net/minecraft/class_', b'net/minecraft/class$')):
                raise ValueError('Unconverted Fabric or intermediary reference in ' + file)
            jar.writestr(file, data)
        for file in sorted(resources.rglob('*')):
            if file.is_file() and file.name != 'drmd.mixins.json':
                jar.write(file, file.relative_to(resources).as_posix())
        for mixin in mixins['mixins'] + mixins['client']:
            jar.getinfo((mixins['package'] + '.' + mixin).replace('.', '/') + '.class')


if __name__ == '__main__':
    package(*map(Path, sys.argv[1:5]), sys.argv[5])
