"""Build Sol 75 with the Sol 74 offline dependencies and matching client settings.
Run at the repository root with the previous ZIP, production JAR and output directory.
"""
from hashlib import sha256
from pathlib import Path
import sys
from zipfile import ZipFile, ZIP_STORED, ZIP_DEFLATED

from package_flight import UPSTREAM, sums

BASE = "682cce4658f9dd765a36cb08816773fbb7d5ad72872d89606a88364e12858140"


def package(base, jar, output):
    if sha256(base.read_bytes()).hexdigest() != BASE:
        raise ValueError("Expected the original Sol 74 offline profile")
    with ZipFile(base) as archive:
        files = {n: archive.read(n) for n in archive.namelist()
                 if not n.startswith("mods/drmd-") and n != "SHA256SUMS.txt"}
    for name, digest in UPSTREAM.items():
        if sha256(files[name]).hexdigest() != digest:
            raise ValueError(name)
    with ZipFile(jar) as mod:
        if mod.testzip() or b"neoforge.75" not in mod.read("META-INF/MANIFEST.MF"):
            raise ValueError("Expected Sol 75 for NeoForge")
        for name in ("client/sky/CubismRingView", "client/screen/MechHangarScreen",
                     "world/contraption/mech/MechCommands", "world/orbit/HaloWorks"):
            mod.getinfo("com/terminaldetector/drmd/" + name + ".class")
        for ext in ("vsh", "fsh", "json"):
            name = "assets/drmd/shaders/core/cubism_halo." + ext
            if mod.read(name) != (Path("src/main/resources") / name).read_bytes():
                raise ValueError("Stale shader " + name)
    files["mods/" + jar.name] = jar.read_bytes()
    if {n for n in files if n.startswith("mods/") and n.endswith(".jar")} != set(UPSTREAM) | {"mods/" + jar.name}:
        raise ValueError("Unexpected mod in profile")
    if b'vanillaFadeMode = "NONE"' not in files["config/DistantHorizons.toml"]:
        raise ValueError("Double fade would overwrite the city")
    guide = files["README-RU.txt"].decode("utf-8-sig").replace("Sol 74 · Дальний рельеф", "Sol 75 · Ореол и механоиды")
    guide = guide.replace("с Sol 71–73.5", "с Sol 71–74")
    files["README-RU.txt"] = (guide + "\nИнструкции для ангара и карты Ореола в SOL75_HALO.md.\n").encode("utf-8-sig")
    files["SOL75_HALO.md"] = Path("SOL75_HALO.md").read_bytes()
    files["Sol75-Gallery.html"] = (output / "Sol75-Gallery.html").read_bytes()
    for image in sorted(output.glob("Sol75-*.png")):
        files["screenshots/" + image.name] = image.read_bytes()
    files["SHA256SUMS.txt"] = sums(files)
    out = output / "Ungravity-Sol75-NeoForge-1.21.1-Halo-Offline.zip"
    with ZipFile(out, "w", compression=ZIP_DEFLATED) as archive:
        for name, data in files.items():
            archive.writestr(name, data, compress_type=ZIP_STORED if name.endswith((".jar", ".png")) else ZIP_DEFLATED)
    with ZipFile(out) as archive:
        for name, data in files.items():
            if archive.read(name) != data:
                raise ValueError(name)
    digest = sums({f.name: f.read_bytes() for f in (out, jar)})
    (output / "Sol75-SHA256.txt").write_bytes(digest)
    print(digest.decode(), end="")


if __name__ == "__main__":
    package(*map(Path, sys.argv[1:]))
