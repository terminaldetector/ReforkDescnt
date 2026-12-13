"""Pinned build inputs for the Forge source set. No Gradle plugin or game installation needed."""
from pathlib import Path
from tempfile import TemporaryDirectory
from zipfile import ZipFile
import hashlib
import shutil
import subprocess

FABRIC_MAVEN = 'https://maven.fabricmc.net'
CENTRAL = 'https://repo.maven.apache.org/maven2'
MAPPINGS_SHA256 = '0656f2619dc6e63f1fbfb06c2e4eaf541cec91853afb8ecd37588b229eca40f7'


def verified(path, digest):
    if not path.is_file():
        return False
    algorithm = 'sha1' if len(digest) == 40 else 'sha256'
    return hashlib.new(algorithm, path.read_bytes()).hexdigest() == digest


def fetch(path, url, digest, offline, cached=()):
    """Install only verified files, including when copying an optional local cache hit."""
    if verified(path, digest):
        return
    path.parent.mkdir(parents=True, exist_ok=True)
    with TemporaryDirectory(dir=path.parent) as temp:
        draft = Path(temp) / path.name
        for candidate in cached:
            if verified(candidate, digest):
                shutil.copyfile(candidate, draft)
                break
        else:
            if offline:
                raise RuntimeError(f'Missing or corrupt offline dependency {path}')
            subprocess.run(['curl', '-fsSL', '--retry', '3', '--max-time', '150',
                            '-o', draft, url], check=True)
        if not verified(draft, digest):
            raise RuntimeError(f'Checksum mismatch for {url}')
        draft.replace(path)


def prepare(work, home, offline):
    root = Path(work) / 'toolchain'
    cache = Path(home) / 'caches'
    modules = cache / 'modules-2/files-2.1'

    def maven(base, group, artifact, version, digest, classifier=''):
        name = f'{artifact}-{version}{classifier}.jar'
        url = f"{base}/{group.replace('.', '/')}/{artifact}/{version}/{name}"
        fetch(root / name, url, digest, offline, (modules / group / artifact / version).glob(f'*/{name}'))
        return root / name

    # Older builds may already have these exact Mojang files cached. A clean build fetches
    # the immutable version document directly instead of following the rolling launcher manifest.
    old = cache / 'fabric-loom/1.21.1'
    fetch(root / 'mojang_minecraft_info.json',
          'https://piston-meta.mojang.com/v1/packages/ff7ef54488da4a711f3c8a781a9f79105bbe801a/1.21.1.json',
          'ab07658fe972925ed0036e383a09e3b4ca6b3f4ee07634233c02a5a1d49a39c9',
          offline, [old / 'mojang_minecraft_info.json'])
    fetch(root / 'minecraft-client.jar',
          'https://piston-data.mojang.com/v1/objects/30c73b1c5da787909b2f73340419fdf13b9def88/client.jar',
          '499f6897d1837516680f3114072d8106e11c9adcd933fe5cf051b551089b0c99',
          offline, [old / 'minecraft-client.jar'])

    # Yarn publishes the joined official -> intermediary -> named mapping. The plain v2
    # classifier lacks the first namespace, so it cannot be joined to Mojang's mappings.
    yarn = root / 'mappings.tiny'
    if not verified(yarn, MAPPINGS_SHA256):
        existing = old / 'net.fabricmc.yarn.1_21_1.1.21.1+build.3-v2/mappings.tiny'
        if verified(existing, MAPPINGS_SHA256):
            data = existing.read_bytes()
        else:
            merged = maven(FABRIC_MAVEN, 'net.fabricmc', 'yarn', '1.21.1+build.3',
                           'e1e548af239c2383f8146bdff144924dcb631d947e429b93901b00b59a0deb7e', '-mergedv2')
            with ZipFile(merged) as archive:
                data = archive.read('mappings/mappings.tiny')
        if hashlib.sha256(data).hexdigest() != MAPPINGS_SHA256:
            raise RuntimeError('Invalid merged mappings for Minecraft 1.21.1')
        yarn.write_bytes(data)

    remapper = maven(FABRIC_MAVEN, 'net.fabricmc', 'tiny-remapper', '0.11.1',
                     '31b7b246923190fd3df59f4b88fafe5ccc7d5daf2bbee093ebfe3071210e1162')
    mapping_io = maven(FABRIC_MAVEN, 'net.fabricmc', 'mapping-io', '0.7.1',
                       '1419e8ee795ca3cf86f707a6a2f10e613257e9c1ce91a1101602c07b7cff7a48')
    annotations = maven(CENTRAL, 'org.jetbrains', 'annotations', '25.0.0',
                        '9c0a1528240d1f732bfeac182e126e76ead2e6dfa157f1ad8e3c891b19281538')
    return root, yarn, remapper, mapping_io, annotations
