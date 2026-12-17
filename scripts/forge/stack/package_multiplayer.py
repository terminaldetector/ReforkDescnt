"""Package a matched NeoForge prerelease for the client and a fresh dedicated server."""
from hashlib import sha256
import json
from pathlib import Path
import subprocess
from tempfile import TemporaryDirectory
import sys
from zipfile import ZipFile, ZipInfo, ZIP_DEFLATED, ZIP_STORED

from package_flight import UPSTREAM, sums


def check_continuum(mod):
    """Check the packaged generator and renderer together, including both older world types."""
    mod.getinfo("META-INF/LICENSE-Cubism")
    package = "com/terminaldetector/drmd/"
    for name in ("client/sky/CubismUpload", "client/sky/CubismPlanetView", "client/sky/CubismRingView",
                 "client/render/MineHull", "entity/MineDeployment", "entity/AirMineTick",
                 "world/contraption/boarding/DeckExitStep", "world/contraption/boarding/VanillaBodyClip", "world/contraption/boarding/FlightHullContact",
                 "world/level/LegacyHaloTerrain", "world/orbit/HaloCitadel", "world/orbit/EarthHalo"):
        mod.getinfo(package + name + ".class")
    for name in ("cubism_planet", "cubism_halo", "cubism_station", "lunar_shell", "meridian"):
        for ext in ("json", "vsh", "fsh"):
            mod.getinfo(f"assets/drmd/shaders/core/{name}.{ext}")
    mixins = json.loads(mod.read("drmd.mixins.json"))
    names = set(mixins["mixins"] + mixins["client"])
    for key in ("CubicDhLevelKeyMixin", "client.CubicDhPayloadMixin", "client.CubicDhNetworkQueueMixin",
                "BoardingWorldMovementMixin", "BoardingServerMovementMixin", "NativeCubicColumnMemoryMixin",
                "NativeCubeSendMixin", "SparseLightPacketMixin", "client.NativeCubicColumnHeaderMixin",
                "client.NativeCubicRenderSnapshotMixin", "client.SparseLightReceiveMixin"):
        if key not in names:
            raise ValueError("Unregistered mixin " + key)
        mod.getinfo(package + "mixin/" + key.replace(".", "/") + ".class")
    for profile in ("ungravity_continuum", "ungravity_cubic_moon", "continuum_light", "continuum_medium",
                    "continuum_realism", "continuum_extreme"):
        legacy = profile.startswith("ungravity_")
        pack = profile if legacy else "engineered_huge"
        data = f"resourcepacks/{pack}/data/"
        mod.getinfo(data + f"drmd/worldgen/world_preset/{profile}.json")
        gen = json.loads(mod.read(data + f"drmd/worldgen/noise_settings/{profile}.json"))
        density = gen["noise_router"]["final_density"]["argument"]
        surface = gen["surface_rule"]["sequence"][0]
        if legacy:
            if density != {"type": "drmd:legacy_halo", "terrain": "drmd:" + profile} or surface["type"] != "drmd:legacy_halo":
                raise ValueError("Missing physical belt in " + profile)
        elif density != "drmd:" + profile or surface != {"type": "drmd:planet_material", "scale": profile[10:]}:
            raise ValueError("Wrong planetary scale in " + profile)


def fresh_profile(base):
    """Take only pinned dependencies from a local distribution. No inherited player config."""
    from package_flight import CONFIG, HERE
    from sol_resources import packs
    upstream = [*UPSTREAM, "LICENSE_bettercubicchunks.txt"]
    if base.is_dir():
        files = {name: (base / name).read_bytes() for name in upstream}
    else:
        with ZipFile(base) as archive:
            files = {name: archive.read(name) for name in upstream}
    profile = HERE / "flight"
    files["config/bettercubicchunks.json"] = (json.dumps(CONFIG, indent=2) + "\n").encode()
    files["config/drmd.properties"] = (profile / "drmd.properties").read_bytes()
    dh = (profile / "DistantHorizons.toml").read_bytes()
    section = b"[client.advanced.graphics.quality]"
    if dh.count(section) != 1 or b"vanillaFadeMode" in dh:
        raise ValueError("Unexpected DH profile")
    files["config/DistantHorizons.toml"] = dh.replace(section, section + b'\n    vanillaFadeMode = "NONE"')
    files["Stream.cmd"] = (profile / "Stream.cmd").read_text().replace("\n", "\r\n").encode("ascii")
    source = profile / "FlightProfile.java"
    files["flight/" + source.name] = source.read_bytes()
    with TemporaryDirectory() as tmp:
        subprocess.run(["javac", "-proc:none", "--release", "21", "-encoding", "UTF-8", "-d", tmp, source], check=True)
        for compiled in Path(tmp).glob("FlightProfile*.class"):
            files["flight/" + compiled.name] = compiled.read_bytes()
    files["SOL81_SURFACE_CHARTS.md"] = Path("SOL81_SURFACE_CHARTS.md").read_bytes()
    files.update(packs())
    return files


def package(previous, jar, output):
    release = jar.name.endswith(("-neoforge.81.jar", "-neoforge.82.jar", "-neoforge.83.jar"))
    continuum = release or jar.name.endswith("-neoforge.80.jar")
    if release:
        version = jar.stem.rsplit(".", 1)[1]
        files = fresh_profile(previous)
    else:
        source = sha256(previous.read_bytes()).hexdigest()
        if source != "2176b8957796580607d720a95c3432d51ceff819b8fcc39deeb0b3751d197f84" and not (
                continuum and source == "40baf2a222e63f0f3f2953503b9baa2307114f4b7bd19adfa34d7e0e16284224"):
            raise ValueError("Expected the verified offline Sol profile")
        version = "80" if continuum else "79"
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
        if mod.testzip() or ("-neoforge." + version).encode() not in mod.read("META-INF/MANIFEST.MF"):
            raise ValueError("Wrong prerelease")
        for name in ("forge/networking/v1/FlightProtocol", "flight/GliderFrames", "network/PlayerStateSync",
                     "network/DroneLoadoutSync", "inventory/FlightRack", "client/render/SolRailField"):
            mod.getinfo("com/terminaldetector/drmd/" + name + ".class")
        if version in ("82", "83"):
            for feature in ("client/input/GameModeShortcut", "client/screen/QuickGameModeScreen",
                            "mixin/GameModeFlightMixin"):
                mod.getinfo("com/terminaldetector/drmd/" + feature + ".class")
            for locale in ("ru_ru", "en_us"):
                language = json.loads(mod.read(f"assets/drmd/lang/{locale}.json"))
                if not language.get("key.drmd.quick_mode") or not language.get("screen.drmd.quick_mode.hint"):
                    raise ValueError(f"Missing game mode controls for {locale}")
        if version == "83":
            mod.getinfo("com/terminaldetector/drmd/mixin/client/UngravityLanguageMixin.class")
            dictionaries = [json.loads(mod.read(f"assets/drmd/lang/{lang}.json")) for lang in ("en_us", "ru_ru")]
            en, ru = dictionaries
            if en.keys() != ru.keys() or any(en[k].count("%s") != ru[k].count("%s") for k in en):
                raise ValueError("Ungravity language keys or arguments differ")
            for locale in ("auto", "en_us", "ru_ru"):
                if not en.get("options.drmd.language." + locale):
                    raise ValueError("Missing language setting " + locale)
        if release:
            for feature in ("world/orbit/HaloFrame", "world/gravity/PlanetWalking",
                            "world/store/PlanetSurfaceIngest", "entity/mob/CubeGuardEntity"):
                mod.getinfo("com/terminaldetector/drmd/" + feature + ".class")
            for egg in ("grav", "cube_guard", "air_mine", "reactor_keeper", "shapes_rocket"):
                mod.getinfo(f"assets/drmd/models/item/spawn_egg_{egg}.json")
            for legacy in ("ungravity_cubic_moon", "ungravity_continuum"):
                if f"resourcepacks/{legacy}/data/minecraft/tags/worldgen/world_preset/normal.json" in mod.namelist():
                    raise ValueError("Obsolete world preset still in creation menu")
        if continuum:
            check_continuum(mod)
            files["config/drmd.properties"] = files["config/drmd.properties"].rstrip() + b"\nmoonShape=ROUND\n"
            files["new-server/continuum.properties.example"] = (
                b"level-type=drmd:continuum_realism\n"
                b"initial-enabled-packs=vanilla,drmd:world_profiles,drmd:ungravity_continuum,drmd:ungravity_cubic_moon,drmd:engineered_huge\n"
                b"allow-flight=true\n"
            )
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
    files["README-RU.txt"] = Path("SOL81_CONTINUUM.md" if release else "SOL80_CONTINUUM.md" if continuum else "SOL79_MULTIPLAYER.md").read_bytes()
    if version in ("82", "83"):
        files["SOL81_CONTINUUM.md"] = files["README-RU.txt"]
        files["README-RU.txt"] = Path("SOL82_QUICK_MODE.md").read_bytes() + (
            "\nПодробная установка и описание мира приведены в SOL81_CONTINUUM.md.\n".encode()
        )
    if version == "83":
        files["SOL82_QUICK_MODE.md"] = files["README-RU.txt"]
        files["README-RU.txt"] = Path("SOL83_LANGUAGE_RU.md").read_bytes()
        files["README-EN.txt"] = Path("SOL83_CHANGELOG_EN.md").read_bytes()
        files["config/drmd.properties"] += b"language=auto\n"
    guide = Path("SOL78_LOADOUT.md").read_text()
    section = guide[guide.index("## Как собрать пару"):guide.index("В галерее приведены кадры")]
    section += "\n\n" + guide[guide.index("Установите гравирельс"):guide.index("Файл `Sol78-Field.html`")]
    files["LOADOUT-RU.md"] = (section.rstrip() + "\n").encode()
    files["SHA256SUMS.txt"] = sums(files)
    output.mkdir(exist_ok=True, parents=True)
    target = output / (f"Ungravity-Sol{version}-NeoForge-1.21.1-Continuum.zip" if continuum else
                       "Ungravity-Sol79-Pre1-NeoForge-1.21.1-Multiplayer.zip")
    if target.resolve() == previous.resolve():
        raise ValueError("Refusing to overwrite the source distribution")
    with ZipFile(target, "w", compression=ZIP_DEFLATED) as archive:
        # Repacks with the same inputs must match the public checksum.
        for name, data in sorted(files.items()):
            entry = ZipInfo(name, (2026, 12, 16, 0, 0, 0))
            entry.create_system = 3
            entry.external_attr = 0o100644 << 16
            archive.writestr(entry, data, compress_type=ZIP_STORED if name.endswith(".jar") else ZIP_DEFLATED)
    with ZipFile(target) as archive:
        if archive.testzip() or set(archive.namelist()) != set(files):
            raise ValueError("Invalid archive")
        for name, data in files.items():
            if archive.read(name) != data:
                raise ValueError(name)
    digest = sums({f.name: f.read_bytes() for f in (target, jar)})
    (output / f"Sol{version}-SHA256.txt").write_bytes(digest)
    print(digest.decode(), end="")


if __name__ == "__main__":
    package(*map(Path, sys.argv[1:]))
