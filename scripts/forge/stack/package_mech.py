"""Build a Sol 75/76/77/78 release with the Sol 74 offline dependencies and matching client settings.
Run at the repository root with the Sol 74 ZIP, production JAR and gallery output directory.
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
        version = next(line.split(": ", 1)[1] for line in mod.read("META-INF/MANIFEST.MF")
                       .decode().splitlines() if line.startswith("Implementation-Version: "))
        sol = version.rsplit("-neoforge.", 1)[-1]
        if mod.testzip() or sol not in ("75", "76", "77", "78") or jar.name != f"drmd-6dof-{version}.jar":
            raise ValueError("Expected the matching versioned NeoForge JAR")
        if sol == "78":
            for cls in ("inventory/FlightRack", "inventory/DroneArsenal", "client/input/ModuleButton",
                        "client/render/SolRocketPods", "client/render/SolToolDeck", "client/render/SolRailField", "energy/ModuleEnergy",
                        "client/render/DroneLoadoutPreview", "client/flight/GuidedMissileClient"):
                mod.getinfo("com/terminaldetector/drmd/" + cls + ".class")
        if sol in ("77", "78"):
            for cls in ("world/portal/gun/PortalFlight", "world/portal/gun/PortalShotFx",
                        "world/portal/mirror/PortalNetwork", "world/portal/mirror/PortalRouterBlock",
                        "world/portal/mirror/PortalTileBlock", "world/portal/mirror/MirrorPanelBlock",
                        "world/reactor/ReactorCycle", "client/screen/BestiaryScreen", "client/portal/PortalMosaic",
                        "mixin/PortalThrownMixin", "mixin/PortalPersistentMixin",
                        "world/portal/PortalBeamPlan", "world/warp/CombatWarpModuleItem", "world/physics/BlastBarrel",
                        "world/enclave/CyberGolems", "client/render/CyberGolemRenderer", "mixin/GravityCreeperMixin",
                        "physics/GravityImpact", "physics/GravityMobMotion", "world/contraption/GravityBlockPull"):
                mod.getinfo("com/terminaldetector/drmd/" + cls + ".class")
            for channel in ("blue", "orange"):
                for state in ("", "linked_"):
                    name = "assets/drmd/textures/block/portal_panel_" + state + channel + ".png"
                    mod.getinfo(name)
                    mod.getinfo(name + ".mcmeta")
        if sol in ("76", "77", "78"):
            mod.getinfo("com/terminaldetector/drmd/world/geometry/PanelContour.class")
            mod.getinfo("com/terminaldetector/drmd/world/contraption/mech/MechPlating$Drum.class")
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
    feature, title = {
        "77": ("Portals", "Порталы, гравизахват и киберголемы"),
        "78": ("Loadout", "Парные модули глайдера"),
    }.get(sol, ("Halo", "Ореол и механоиды"))
    notes = f"SOL{sol}_{feature.upper()}.md"
    gallery = f"Sol{sol}-Gallery.html"
    guide = files["README-RU.txt"].decode("utf-8-sig").replace("Sol 74 · Дальний рельеф", f"Sol {sol} · {title}")
    guide = guide.replace("с Sol 71–73.5", f"с Sol 71–{int(sol)-1}")
    files["README-RU.txt"] = (guide + f"\nОбновления и управление см. в {notes}.\n").encode("utf-8-sig")
    files[notes] = Path(notes).read_bytes()
    files[gallery] = (output / gallery).read_bytes()
    replay = output / "Sol78-Field.html"
    if sol == "78" and replay.is_file():
        files[replay.name] = replay.read_bytes()
    for image in sorted(output.glob(f"Sol{sol}-*.png")):
        files["screenshots/" + image.name] = image.read_bytes()
    files["SHA256SUMS.txt"] = sums(files)
    out = output / f"Ungravity-Sol{sol}-NeoForge-1.21.1-{feature}-Offline.zip"
    with ZipFile(out, "w", compression=ZIP_DEFLATED) as archive:
        for name, data in files.items():
            archive.writestr(name, data, compress_type=ZIP_STORED if name.endswith((".jar", ".png")) else ZIP_DEFLATED)
    with ZipFile(out) as archive:
        for name, data in files.items():
            if archive.read(name) != data:
                raise ValueError(name)
    digest = sums({f.name: f.read_bytes() for f in (out, jar)})
    (output / f"Sol{sol}-SHA256.txt").write_bytes(digest)
    print(digest.decode(), end="")


if __name__ == "__main__":
    package(*map(Path, sys.argv[1:]))
