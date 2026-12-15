"""Package a matched NeoForge prerelease for the client and a fresh dedicated server."""
from hashlib import sha256
import json
from pathlib import Path
import subprocess
from tempfile import TemporaryDirectory
import sys
from zipfile import ZipFile, ZIP_DEFLATED, ZIP_STORED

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


def package(previous, jar, output):
    continuum = jar.name.endswith("-neoforge.80.jar")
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
    files["README-RU.txt"] = Path("SOL80_CONTINUUM.md" if continuum else "SOL79_MULTIPLAYER.md").read_bytes()
    guide = Path("SOL78_LOADOUT.md").read_text()
    section = guide[guide.index("## Как собрать пару"):guide.index("В галерее приведены кадры")]
    section += "\n\n" + guide[guide.index("Установите гравирельс"):guide.index("Файл `Sol78-Field.html`")]
    files["LOADOUT-RU.md"] = (section.rstrip() + "\n").encode()
    files["SHA256SUMS.txt"] = sums(files)
    output.mkdir(exist_ok=True, parents=True)
    target = output / ("Ungravity-Sol80-NeoForge-1.21.1-Continuum.zip" if continuum else
                       "Ungravity-Sol79-Pre1-NeoForge-1.21.1-Multiplayer.zip")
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
    (output / f"Sol{version}-SHA256.txt").write_bytes(digest)
    print(digest.decode(), end="")


if __name__ == "__main__":
    package(*map(Path, sys.argv[1:]))
