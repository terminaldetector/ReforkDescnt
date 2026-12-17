"""Package a verified local Continuum ZIP for distribution without upstream JARs.

python scripts/forge/stack/public_profile.py <private-Continuum.zip> <output-folder>
"""
from hashlib import sha1, sha256, sha512
import json
from pathlib import Path
import re
import subprocess
import sys
from tempfile import TemporaryDirectory
from zipfile import ZipFile, ZipInfo, ZIP_DEFLATED, ZIP_STORED

from package_flight import HERE, UPSTREAM
import cubic
import neoforge
sys.path.insert(0, str(HERE.parents[1]))
from package_cubic_stack import STACK

DH = next(item for item in STACK if item[0] == "distanthorizons")
URLS = {"mods/" + cubic.LIBRARY: cubic.URL, "mods/" + DH[2]: DH[3],
        "mods/" + neoforge.CREATE_URL.rsplit("/", 1)[1]: neoforge.CREATE_URL}

SETUP = """Ungravity Sol · Java 21 · Minecraft 1.21.1 · NeoForge 21.1.219

Extract the complete Setup ZIP into a new folder. Close Minecraft.
Run InstallMods.cmd on Windows or run 'java -cp . InstallMods' here on Linux or macOS.
The helper downloads three mods directly from their publishers and checks their SHA-256 hashes.
Existing matching files are reused. A conflict stops setup. No GitHub account is needed.
After success copy mods, config and resourcepacks into a fresh NeoForge instance.
Keep existing worlds in their original profile. Do not switch their coordinate format.
For manual setup place the three files listed below in mods and rerun the helper to verify them.

Распакуйте весь архив Setup в пустую папку. Закройте игру.
В Windows запустите InstallMods.cmd. В Linux и macOS выполните здесь 'java -cp . InstallMods'.
Установщик скачает три мода у авторов и проверит SHA-256. Регистрация не нужна.
Уже скачанные подходящие файлы сохраняются. При конфликте установка останавливается.
После проверки скопируйте mods, config и resourcepacks в новый профиль NeoForge.
Старые миры оставьте в исходном профиле. Не меняйте формат координат.
Для ручной установки скачайте эти три файла в mods и запустите проверку повторно.

"""


def archive(path, files):
    with ZipFile(path, "x") as out:
        for name, content in sorted(files.items()):
            entry = ZipInfo(name, (2026, 12, 17, 0, 0, 0))
            entry.external_attr = 0o100644 << 16
            out.writestr(entry, content, compress_type=ZIP_STORED if name.endswith(".jar") else ZIP_DEFLATED)
    with ZipFile(path) as result:
        if result.testzip() or any(n.endswith(tuple(UPSTREAM)) for n in result.namelist()):
            raise ValueError("Unexpected public profile content")
    print(sha256(path.read_bytes()).hexdigest(), path.name)


def installer(core, records):
    rows = ",\n            ".join(
        'new Mod("{}", "{}", {}, "{}")'.format(Path(row["path"]).name, row["downloads"][0],
                                              row["fileSize"], UPSTREAM[row["path"]]) for row in records)
    source = (HERE / "InstallMods.java.in").read_text(encoding="utf-8")
    source = source.replace("/* CORE_JAR */", Path(core).name).replace("/* PINNED_MODS */", rows)
    files = {"InstallMods.java": source.encode(),
             "InstallMods.cmd": (b'@echo off\r\nsetlocal\r\ncd /d "%~dp0" || exit /b 1\r\n'
                                 b'java -cp . InstallMods\r\nset "code=%errorlevel%"\r\npause\r\nexit /b %code%\r\n')}
    with TemporaryDirectory() as dest:
        src = Path(dest) / "InstallMods.java"
        src.write_bytes(files["InstallMods.java"])
        subprocess.run(["javac", "--release", "21", "-proc:none", "-encoding", "UTF-8", str(src)], check=True)
        files.update({p.name: p.read_bytes() for p in Path(dest).glob("InstallMods*.class")})
    files["SETUP.txt"] = (SETUP + "\n\n".join(
        f"{name}\n{url}\nSHA-256  {UPSTREAM[name]}" for name, url in URLS.items()) + "\n").encode()
    return files


def checksums(files):
    hashes = {name: sha256(data).hexdigest() for name, data in files.items()}
    hashes.update(UPSTREAM)
    return "".join(f"{digest}  {name}\n" for name, digest in sorted(hashes.items())).encode()


def package(source, output):
    files, records = {}, []
    if set(URLS) != set(UPSTREAM):
        raise ValueError("The dependency list has changed")
    with ZipFile(source) as src:
        checks = {name: digest for digest, name in (
            row.split("  ", 1) for row in src.read("SHA256SUMS.txt").decode().splitlines())}
        if len(src.namelist()) != len(checks) + 1 or set(src.namelist()) != set(checks) | {"SHA256SUMS.txt"}:
            raise ValueError("Invalid private package index")
        for name, digest in checks.items():
            if not re.fullmatch(r"[\w+.-]+(?:/[\w+.-]+)*", name) or {".", ".."} & set(name.split("/")):
                raise ValueError("Unsafe path")
            data = src.read(name)
            if sha256(data).hexdigest() != digest:
                raise ValueError(name)
            if name in UPSTREAM:
                if digest != UPSTREAM[name]:
                    raise ValueError("Unexpected dependency " + name)
                records.append(dict(path=name, downloads=[URLS[name]], fileSize=len(data),
                                    env=dict(client="required", server="required"),
                                    hashes=dict(sha1=sha1(data).hexdigest(), sha512=sha512(data).hexdigest())))
            else:
                files[name] = data
    if len(records) != 3 or len([n for n in files if n.startswith("resourcepacks/")]) != 3:
        raise ValueError("Incomplete profile")
    [core] = [n for n in files if n.startswith("mods/") or n.lower().endswith(".jar")]
    match = re.fullmatch(r"mods/drmd-6dof-(1\.1\.36-stage-b\.12\.\d+-neoforge\.(\d+))\.jar", core)
    if not match or json.loads(files["config/bettercubicchunks.json"])["positionPacking"] != "HUGE":
        raise ValueError("Unexpected profile")
    version, number = match.groups()
    base = f"Ungravity-Sol{number}-NeoForge-1.21.1"
    output.mkdir(parents=True, exist_ok=True)
    index = dict(formatVersion=1, game="minecraft", name=f"Ungravity Sol {number} · Continuum",
                 versionId=version, files=records, dependencies=dict(minecraft="1.21.1", neoforge=neoforge.VERSION))
    overrides = {k: v for k, v in files.items() if not k.endswith((".cmd", ".class", ".java"))}
    overrides["SHA256SUMS.txt"] = checksums(overrides)
    pack = {"overrides/" + name: data for name, data in overrides.items()}
    pack["modrinth.index.json"] = (json.dumps(index, indent=2, ensure_ascii=False) + "\n").encode()
    files.update(installer(core, records))
    files["SHA256SUMS.txt"] = checksums(files)
    archive(output / (base + "-Continuum.mrpack"), pack)
    archive(output / (base + "-Setup.zip"), files)


if __name__ == "__main__":
    package(*map(Path, sys.argv[1:]))
