"""Build Sol 74 with the Sol 73.5 offline dependencies and matching client settings.
Run at the repository root with the previous ZIP, production JAR and output directory.
"""
from hashlib import sha256
from pathlib import Path
import sys
from zipfile import ZipFile, ZIP_STORED, ZIP_DEFLATED

from package_flight import UPSTREAM, sums

BASE = "f8db1b7e818191e643a7ca301fafe59e75cf3d14c4d66ba1229ab748c8065d1a"


def package(base, jar, output):
    if sha256(base.read_bytes()).hexdigest() != BASE:
        raise ValueError("Expected the original Sol 73.5 offline profile")
    with ZipFile(base) as archive:
        files = {n: archive.read(n) for n in archive.namelist()
                 if not n.startswith("mods/drmd-") and n != "SHA256SUMS.txt"}
    for name, digest in UPSTREAM.items():
        if sha256(files[name]).hexdigest() != digest:
            raise ValueError(name)
    with ZipFile(jar) as mod:
        if mod.testzip() or b"neoforge.74" not in mod.read("META-INF/MANIFEST.MF"):
            raise ValueError("Expected Sol 74 for NeoForge")
        for name in ("HorizonSurfaceDepth", "DhAirPerspective", "MeshSurfaceReader$Footprint"):
            mod.getinfo("com/terminaldetector/drmd/client/planet/" + name + ".class")
        for ext in ("vsh", "fsh", "json"):
            name = "assets/drmd/shaders/core/horizon_world." + ext
            if mod.read(name) != (Path("src/main/resources") / name).read_bytes():
                raise ValueError("Stale shader " + name)
    files["mods/" + jar.name] = jar.read_bytes()
    if {n for n in files if n.startswith("mods/") and n.endswith(".jar")} != set(UPSTREAM) | {"mods/" + jar.name}:
        raise ValueError("Unexpected mod in profile")
    if b'vanillaFadeMode = "NONE"' not in files["config/DistantHorizons.toml"]:
        raise ValueError("Double fade would overwrite the city")
    guide = files["README-RU.txt"].decode("utf-8-sig").replace("Sol 73.5 · Меридиан", "Sol 74 · Дальний рельеф")
    files["README-RU.txt"] = guide.replace("с Sol 71–73.4", "с Sol 71–73.5").encode("utf-8-sig")
    files["SOL74_HORIZON.md"] = Path("SOL74_HORIZON.md").read_bytes()
    files["Sol74-Horizon.html"] = (output / "Sol74-Horizon.html").read_bytes()
    for image in sorted(output.glob("Sol74-*.png")):
        files["screenshots/" + image.name] = image.read_bytes()
    files["SHA256SUMS.txt"] = sums(files)
    out = output / "Ungravity-Sol74-NeoForge-1.21.1-Horizon-Offline.zip"
    with ZipFile(out, "w", compression=ZIP_DEFLATED) as archive:
        for name, data in files.items():
            archive.writestr(name, data, compress_type=ZIP_STORED if name.endswith((".jar", ".png")) else ZIP_DEFLATED)
    with ZipFile(out) as archive:
        for name, data in files.items():
            if archive.read(name) != data:
                raise ValueError(name)
    digest = sums({f.name: f.read_bytes() for f in (out, jar)})
    (output / "Sol74-SHA256.txt").write_bytes(digest)
    print(digest.decode(), end="")


if __name__ == "__main__":
    package(*map(Path, sys.argv[1:]))
