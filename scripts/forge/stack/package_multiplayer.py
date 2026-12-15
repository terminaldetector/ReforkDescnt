"""Package a matched NeoForge prerelease for the client and a fresh dedicated server."""
from hashlib import sha256
import json
from pathlib import Path
import subprocess
from tempfile import TemporaryDirectory
import sys
from zipfile import ZipFile, ZIP_DEFLATED, ZIP_STORED

from package_flight import UPSTREAM, sums


def package(previous, jar, output):
    if sha256(previous.read_bytes()).hexdigest() != "2176b8957796580607d720a95c3432d51ceff819b8fcc39deeb0b3751d197f84":
        raise ValueError("Expected the verified Sol 78 profile")
    with ZipFile(previous) as archive:
        files = {n: archive.read(n) for n in archive.namelist()
                 if n in UPSTREAM or n.startswith(("config/", "LICENSE", "NOTICE", "Stream.cmd", "flight/"))}
    for name, digest in UPSTREAM.items():
        if sha256(files[name]).hexdigest() != digest:
            raise ValueError(name)
    config = json.loads(files["config/bettercubicchunks.json"])
    if config.get("positionPacking") != "HUGE":
        raise ValueError("Missing HUGE on the dedicated server")
    with ZipFile(jar) as mod:
        if mod.testzip() or b"-neoforge.79" not in mod.read("META-INF/MANIFEST.MF"):
            raise ValueError("Wrong prerelease")
        for name in ("forge/networking/v1/FlightProtocol", "flight/GliderFrames", "network/PlayerStateSync",
                     "network/DroneLoadoutSync", "inventory/FlightRack", "client/render/SolRailField"):
            mod.getinfo("com/terminaldetector/drmd/" + name + ".class")
    files["mods/" + jar.name] = jar.read_bytes()
    check = Path(__file__).with_name("CheckSolServer.java")
    files[check.name] = check.read_bytes()
    # Client installs often ship a Java runtime without javac. Compile only during packaging.
    with TemporaryDirectory() as dest:
        subprocess.run(["javac", "-proc:none", "--release", "21", "-encoding", "UTF-8",
                        "-d", dest, str(check)], check=True)
        for bytecode in sorted(Path(dest).glob("CheckSolServer*.class")):
            files[bytecode.name] = bytecode.read_bytes()
    files["CheckSolServer.cmd"] = (
        '@echo off\r\nsetlocal\r\ncd /d "%~dp0" || exit /b 1\r\n'
        'java -cp . CheckSolServer\r\nset "code=%errorlevel%"\r\npause\r\nexit /b %code%\r\n'
    ).encode("ascii")
    files["README-RU.txt"] = Path("SOL79_MULTIPLAYER.md").read_bytes()
    guide = Path("SOL78_LOADOUT.md").read_text()
    section = guide[guide.index("## Как собрать пару"):guide.index("В галерее приведены кадры")]
    section += "\n\n" + guide[guide.index("Установите гравирельс"):guide.index("Файл `Sol78-Field.html`")]
    files["LOADOUT-RU.md"] = (section.rstrip() + "\n").encode()
    files["SHA256SUMS.txt"] = sums(files)
    output.mkdir(exist_ok=True, parents=True)
    target = output / "Ungravity-Sol79-Pre1-NeoForge-1.21.1-Multiplayer.zip"
    with ZipFile(target, "w", compression=ZIP_DEFLATED) as archive:
        for name, data in files.items():
            archive.writestr(name, data, compress_type=ZIP_STORED if name.endswith(".jar") else ZIP_DEFLATED)
    with ZipFile(target) as archive:
        if archive.testzip() or set(archive.namelist()) != set(files):
            raise ValueError("Invalid archive")
        for name, data in files.items():
            if archive.read(name) != data:
                raise ValueError(name)
    digest = sums({f.name: f.read_bytes() for f in (target, jar)})
    (output / "Sol79-SHA256.txt").write_bytes(digest)
    print(digest.decode(), end="")


if __name__ == "__main__":
    package(*map(Path, sys.argv[1:]))
