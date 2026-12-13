"""Run a clean install and failure cases on temporary profiles, using only a primed local cache."""
import hashlib
from pathlib import Path
import subprocess
import sys
from tempfile import TemporaryDirectory
from zipfile import ZipFile


def verify(jar, home, tmp):
    with ZipFile(jar) as setup:
        rows = [line.split('\t') for line in setup.read('stack/index.tsv').decode().splitlines()]
    with ZipFile(jar.with_suffix('.zip')) as windows:
        assert windows.read('Ungravity-Setup.jar') == jar.read_bytes()
        assert b'Ungravity-Setup.jar' in windows.read('Install.cmd')
        windows.read('README.txt').decode('utf-8-sig')

    def run(folder, loader='neoforge', *options, ok=True, user=home):
        result = subprocess.run(['java', f'-Duser.home={user}', '-jar', jar, loader, folder,
                                 '--offline', *options], capture_output=True, text=True)
        assert result.returncode == (0 if ok else 1), result.stdout + result.stderr
        assert not list(folder.glob('.ug-setup-*'))
        print(loader, folder.name, (result.stdout if ok else result.stderr).strip().splitlines()[-1])

    for loader, flags in [('forge', []), ('neoforge', []), ('neoforge', ['--dh'])]:
        dest = tmp / ('Профиль ' + loader + ''.join(flags))
        groups = {'both', loader}
        if flags:
            groups.add('dh')
        expected = {dest / name: digest for group, name, digest, _ in rows if group in groups}
        run(dest, loader, *flags)
        timestamps = {path: path.stat().st_mtime_ns for path in expected}
        run(dest, loader, *flags, user=tmp / 'empty')
        assert {p for p in dest.rglob('*') if p.is_file()} == set(expected)
        for path, digest in expected.items():
            assert path.stat().st_mtime_ns == timestamps[path]
            assert hashlib.sha256(path.read_bytes()).hexdigest() == digest
        run(dest, 'neoforge' if loader == 'forge' else 'forge', ok=False)
        mod = next(dest.glob('mods/drmd-*.jar'))
        mod.write_bytes(b'custom')
        run(dest, loader, *flags, ok=False)
        assert mod.read_bytes() == b'custom'

    for path in ['saves/test/level.dat', 'world/level.dat', 'config/bettercubicchunks.json']:
        folder = tmp / path.split('/')[0] / 'old'
        marker = folder / path
        marker.parent.mkdir(parents=True)
        marker.write_text('{"positionPacking":"TALL"}')
        run(folder, ok=False)
        assert not (folder / 'mods').exists()
        assert marker.read_text() == '{"positionPacking":"TALL"}'

    cache = tmp / 'empty' / '.ungravity/downloads'
    cache.mkdir(parents=True, exist_ok=True)
    for _, _, digest, url in rows:
        if url != '-':
            (cache / digest).write_bytes(b'bad download')
    bad = tmp / 'corrupt-cache'
    run(bad, user=tmp / 'empty', ok=False)
    assert not list(bad.iterdir())
    run(tmp / 'unsupported', 'forge', '--dh', ok=False)


if __name__ == '__main__':
    with TemporaryDirectory() as scratch:
        verify(Path(sys.argv[1]), Path(sys.argv[2]) if len(sys.argv) > 2 else Path.home(), Path(scratch))
