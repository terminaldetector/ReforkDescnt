"""Build the Forge artifact in an isolated directory. Inputs are hash-checked before use."""
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
import hashlib
import json
import os
import shutil
import subprocess
import sys
import zipfile

import map_join
from package import package

VERSION = '1.21.1-52.1.2'
BASE = 'https://maven.minecraftforge.net/net/minecraftforge/forge/' + VERSION
INSTALLER = '38158e172116ef574868526da010fca8a9136c369843074d579394fba8edf417'
EXTRAS = '9d48cb0a40299d283248fdad8b02c6d175c45b27f9bec48ef63d7ee8a4ee3066'
CENTRAL = 'https://repo.maven.apache.org/maven2/'


def verified(path, digest):
    return path.is_file() and hashlib.new('sha1' if len(digest) == 40 else 'sha256', path.read_bytes()).hexdigest() == digest


def fetch(path, url, digest, offline):
    if verified(path, digest):
        return
    if offline:
        raise RuntimeError(f'Missing or corrupt offline dependency {path}')
    path.parent.mkdir(parents=True, exist_ok=True)
    temp = path.with_suffix(path.suffix + '.download')
    subprocess.run(['curl', '-fsSL', '--retry', '3', '--max-time', '150', '-o', temp, url], check=True)
    if not verified(temp, digest):
        raise RuntimeError(f'Checksum mismatch for {url}')
    temp.replace(path)


def tool(cache, group, name, version):
    hits = sorted((cache / group / name / version).glob(f'*/{name}-{version}.jar'))
    if not hits:
        raise RuntimeError(f'Loom build tool missing: {group}:{name}:{version}')
    return hits[0]


def build(work, home, resources, output, edition, offline):
    work.mkdir(exist_ok=True, parents=True)
    output.parent.mkdir(exist_ok=True, parents=True)
    mc = home/'caches/fabric-loom/1.21.1'
    yarn = mc/'net.fabricmc.yarn.1_21_1.1.21.1+build.3-v2/mappings.tiny'
    vanilla = json.loads((mc/'mojang_minecraft_info.json').read_bytes())
    installer = work/'installer.jar'
    extras = work/'mixinextras.jar'
    fetch(installer, f'{BASE}/forge-{VERSION}-installer.jar', INSTALLER, offline)
    fetch(extras, CENTRAL + 'io/github/llamalad7/mixinextras-forge/0.4.1/mixinextras-forge-0.4.1.jar', EXTRAS, offline)
    with zipfile.ZipFile(installer) as archive:
        version = json.loads(archive.read('version.json'))
        profile = json.loads(archive.read('install_profile.json'))
    libraries = work/'libraries'
    modules = home/'caches/modules-2/files-2.1'
    deps = {}
    cp = []
    for lib in version['libraries'] + vanilla['libraries'] + profile['libraries']:
        a = lib['downloads']['artifact']
        if 'natives-' in a['path'] or not a['url']:
            continue
        path = libraries/a['path']
        deps[path] = a
        if (lib in version['libraries'] or lib in vanilla['libraries']) and not lib['name'].startswith('net.minecraftforge:forge:'):
            cp.append(path)
    deps[work/'client.txt'] = vanilla['downloads']['client_mappings']
    with ThreadPoolExecutor(6) as pool:
        futures = [pool.submit(fetch, path, a['url'], a['sha1'], offline) for path, a in deps.items()]
        for future in futures:
            future.result()

    tools = [tool(modules, 'net.fabricmc', 'tiny-remapper', '0.11.1'),
             tool(modules, 'net.fabricmc', 'mapping-io', '0.7.1'),
             libraries/'net/minecraftforge/srgutils/0.5.10/srgutils-0.5.10.jar']
    tools.extend((libraries/'org/ow2/asm').glob('*/9.7.1/*.jar'))
    toolcp = os.pathsep.join(map(str, [work, *tools]))
    source = Path('scripts/forge/ForgeRemap.java')
    subprocess.run(['javac', '-proc:none', '-cp', toolcp, '-d', work, source], check=True)
    remap = ['java', '-Xmx1800m', '-cp', toolcp, 'ForgeRemap']
    tsrg = work/'client.TSRG2'
    subprocess.run([*remap, 'maps', work/'client.txt', tsrg], check=True)
    directory = libraries/'net/minecraftforge/forge'/VERSION
    patched = directory/f'forge-{VERSION}-client.jar'
    expected = profile['data']['PATCHED_SHA']['client'].strip("'")
    if not verified(patched, expected):
        # Only a scratch launcher profile is ever written. Preseed official files so the
        # installer can patch a client without a launcher account or any network calls.
        root = work/'versions/1.21.1'
        root.mkdir(exist_ok=True, parents=True)
        if not verified(mc/'minecraft-client.jar', vanilla['downloads']['client']['sha1']):
            raise ValueError('Invalid cached vanilla client')
        shutil.copyfile(mc/'minecraft-client.jar', root/'1.21.1.jar')
        shutil.copyfile(mc/'mojang_minecraft_info.json', root/'1.21.1.json')
        launcher = work/'launcher_profiles.json'
        if not launcher.exists():
            launcher.write_text('{}')
        mappings = libraries/'net/minecraft/client/1.21.1/client-1.21.1-mappings.tsrg'
        subprocess.run([*remap, 'maps', work/'client.txt', mappings], check=True)
        with (work/'install.log').open('w') as log:
            subprocess.run(['java', '-XX:ActiveProcessorCount=2', '-jar', installer, '--offline', '--installClient', '.'],
                           cwd=work, stdout=log, stderr=subprocess.STDOUT, check=True)
        if not verified(patched, expected):
            raise ValueError(f'Forge binary patch failed, see {work}/install.log')

    universal = directory/f'forge-{VERSION}-universal.jar'
    csv = next((libraries/'de/oceanlabs/mcp/mcp_config').glob('*/*-srg2off.jar'))
    access = Path('src/forge/resources/META-INF/accesstransformer.cfg')
    tiny, rules, game = work/'dev.tiny', work/'at.cfg', work/'game.jar'
    key = hashlib.sha256()
    for file in [source, Path(map_join.__file__), yarn, access, installer]:
        key.update(file.read_bytes())
    stamp = work/'game.sha256'
    if not (tiny.exists() and game.exists() and stamp.exists() and stamp.read_text() == key.hexdigest()):
        map_join.join(tsrg, yarn, tiny)
        map_join.access(universal, csv, access, rules)
        game.unlink(missing_ok=True)
        subprocess.run([*remap, 'dev', tiny, rules, game, patched, universal], check=True)
        stamp.write_text(key.hexdigest())

    with zipfile.ZipFile(extras) as archive:
        (work/'extras.jar').write_bytes(archive.read('META-INF/jars/MixinExtras-0.4.1.jar'))
    cp = [game, work/'extras.jar', tool(modules, 'org.jetbrains', 'annotations', '25.0.0'), *cp]
    generated, classes = work/'shared-src', work/'forge-classes'
    for directory in (generated, classes):
        if directory.exists():
            shutil.rmtree(directory)
        directory.mkdir()
    subprocess.run([sys.executable, 'scripts/forge_sources.py', generated], check=True)
    sources = sorted([*generated.rglob('*.java'), *Path('src/forge/java').rglob('*.java')])
    args = work/'javac.args'
    args.write_text(''.join('"' + name.as_posix() + '"\n' for name in sources))
    subprocess.run(['javac', '-J-Xmx1800m', '-J-XX:ActiveProcessorCount=2', '--release', '21', '-proc:none',
                    '-encoding', 'UTF-8', '-cp', os.pathsep.join(map(str, dict.fromkeys(cp))), '-d', classes,
                    '@' + str(args)], check=True)
    prod = work/'forge-mojmap.jar'
    prod.unlink(missing_ok=True)
    subprocess.run([*remap, 'prod', tiny, game, prod, classes], check=True)
    draft = work/'forge-package.jar'
    package(prod, extras, resources, draft, edition)
    shutil.copyfile(draft, output)
    print(output, hashlib.sha256(output.read_bytes()).hexdigest())


if __name__ == '__main__':
    build(*map(Path, sys.argv[1:5]), sys.argv[5], sys.argv[6].lower() == 'true')
