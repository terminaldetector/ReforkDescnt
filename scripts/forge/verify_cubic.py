#!/usr/bin/env python3
"""Run a two-boot Forge 1.21.1 cubic-world probe without opening any existing save.

Usage: python3 scripts/forge/verify_cubic.py /path/to/installed/server [--scale light|medium|realism|extreme]
Requires Java 21, Forge shim + libraries, installed mods (including mods/ungravity),
and an already accepted EULA. A fresh subdirectory retains the save, commands and logs.
"""
import argparse
import hashlib
import json
from pathlib import Path
import re
import shutil
import subprocess
import sys
import tempfile
import time

SHIM = "forge-1.21.1-52.1.2-shim.jar"
# Independent reference dimensions. A generator regression must not move our probes with it.
SCALES = {"light": (64000, 17500), "medium": (128000, 35000),
          "realism": (256000, 70000), "extreme": (512000, 140000)}
# Flat polar pad outside both the lunar bore and the Earth's mine network.
X, Z = 2088, 8
MOON_BASE = 10064
WOOLS = ("red", "blue", "lime", "yellow", "orange", "cyan", "magenta", "purple", "pink", "white")


class Layout:
    def __init__(self, scale=None):
        self.scale = scale
        diameter, edge = SCALES[scale] if scale else (16384, 70000)
        self.preset = "drmd:continuum_" + scale if scale else "drmd:ungravity_cubic_moon"
        self.profile = (f"Ungravity profile {self.preset} (UNGRAVITY) uses NATIVE_CUBIC "
                        f"at Y [{-diameter}..523296)")
        top = MOON_BASE + edge
        self.crust = (MOON_BASE + 8, top - 8)
        self.markers = {MOON_BASE: "gold_block", top - 1: "diamond_block", 523287: "emerald_block"}
        if scale:
            self.core = 64 - diameter // 2
            self.south = -diameter + 8
            self.markers.update({self.core: "lapis_block", self.south: "iron_block"})
        # Exercise signed 12-bit (vanilla) and 16-bit (TALL) aliases on both sides of Y=0.
        aliases = sorted({(y + n // 2) % n - n // 2 for n in (4096, 65536)
                          for y in self.markers} - self.markers.keys())
        self.witnesses = {y: WOOLS[i] + "_wool" for i, y in enumerate(aliases)}
        self.cells = self.witnesses | self.markers
        # The upper crust sample and the last lunar block need not occupy the same cube.
        self.tickets = list(self.cells)
        for y in self.crust:
            if all(y // 16 != loaded // 16 for loaded in self.tickets):
                self.tickets.append(y)


OW = "execute in minecraft:overworld"
ANSI = re.compile(r"\x1b\[[0-9;]*m")


def require(ok, message):
    if not ok:
        raise RuntimeError(message)


def prepare(root, layout):
    eula = root / "eula.txt"
    require(re.search(r"(?im)^eula\s*=\s*true\s*$", eula.read_text()), "Fixture EULA not accepted")
    run = Path(tempfile.mkdtemp(prefix="probe-", dir=root))
    print(f"Evidence: {run}", flush=True)
    shutil.copy2(eula, run)
    shutil.copy2(root / SHIM, run)
    (run / "libraries").symlink_to((root / "libraries").resolve(), target_is_directory=True)
    shutil.copytree(root / "mods", run / "mods")
    jars = {str(p.relative_to(run)): hashlib.sha256(p.read_bytes()).hexdigest()
            for p in sorted((run / "mods").rglob("*.jar"))}
    (run / "jars.json").write_text(json.dumps(jars, indent=2) + "\n")
    (run / "config").mkdir()
    (run / "config/bettercubicchunks.json").write_text(json.dumps({
        "positionPacking": "HUGE", "maxConcurrentCubeGeneration": 1,
        "verticalLoadDistance": 8, "verticalGenerationLookahead": 2, "debugLogging": True
    }) + "\n")
    (run / "server.properties").write_text(f"""server-ip=127.0.0.1
server-port=0
online-mode=false
white-list=true
view-distance=2
simulation-distance=3
max-tick-time=120000
level-name=ProbeMoon
level-seed=314159
level-type={layout.preset}
initial-enabled-packs=vanilla,drmd:world_profiles,drmd:ungravity_continuum,drmd:ungravity_cubic_moon{",drmd:engineered_huge" if layout.scale else ""}
initial-disabled-packs=drmd:lunar_column,drmd:advanced_column,drmd:aeris_demo
""")
    return run


class Console:
    def __init__(self, process, log, commands, timeout):
        self.process = process
        self.log = log
        self.commands = commands
        self.deadline = time.monotonic() + timeout
        self.batch_id = 0

    def wait(self, marker):
        output = ""
        while marker not in output:
            output += self.log.read()
            if marker in output:
                break
            require(self.process.poll() is None, f"Forge exited before {marker!r}. See {self.log.name}")
            require(time.monotonic() < self.deadline, f"Timeout waiting for {marker!r}. See {self.log.name}")
            time.sleep(.1)
        return ANSI.sub("", output)

    def send(self, *commands):
        text = "\n".join(commands) + "\n"
        self.commands.write(text)
        self.commands.flush()
        self.process.stdin.write(text)
        self.process.stdin.flush()

    def batch(self, *commands):
        self.batch_id += 1
        tag = f"UG_BATCH_{self.batch_id}_DONE"
        self.send(*commands, "say " + tag)
        return self.wait("[Server] " + tag)


def probe(console, create, layout):
    startup = console.wait("Done (")
    startup += console.batch("datapack list enabled",
                             "execute in minecraft:the_nether run say UG_NETHER",
                             "execute in minecraft:the_end run say UG_END")
    for required in ("MinecraftForge v52.1.2 Initialized", "Position packing: HUGE", layout.profile,
                     "Unknown dimension 'minecraft:the_nether'", "Unknown dimension 'minecraft:the_end'"):
        require(required in startup, f"Missing startup evidence: {required}")
    if layout.scale:
        require(re.search(r"data pack\(s\) enabled:.*\[drmd:engineered_huge\b", startup),
                "Missing active engineered_huge pack")
        require("Saved Ungravity profile differs" not in startup, "Saved planetary profile mismatch")
    loaded = console.batch(f"{OW} run forceload add {X} {Z}",
                           *(f"{OW} run bcc load {X} {y} {Z} 0 600" for y in layout.tickets))
    for y in layout.tickets:
        require(f"Loading cubes within 0 of [{X}, {y}, {Z}]" in loaded, f"Load ticket refused at Y={y}")

    # A sentinel can answer 'air' before the generator or disk read finishes.
    while True:
        cubes = console.batch(*(f"{OW} run bcc cube {X} {y} {Z}" for y in layout.tickets))
        missing = [y for y in layout.tickets if not re.search(
            rf"y=\s*{y // 16 * 16}\.\.\s*{y // 16 * 16 + 15}\s+FULL\b", cubes)]
        if not missing:
            break
        require(time.monotonic() < console.deadline, f"Cubes not FULL: {missing}")
        time.sleep(2)

    # Check natural lunar crust just inside each pole before any edits. The exact bounds
    # can be air because the native density is interpolated on an eight-block lattice.
    if create:
        tests = {f"UG_CRUST_{y}": f"unless block {X} {y} {Z} minecraft:air" for y in layout.crust}
        tests["UG_VACUUM"] = f"if block {X} 523287 {Z} minecraft:air"
        if layout.scale:
            tests["UG_SOUTH_VACUUM"] = f"if block {X} {layout.south} {Z} minecraft:air"
            # A vein or cave can intersect one point. Require actual rock in this FULL core
            # cube before edits, never count a liquid or a missing cube as solid ground.
            floor = layout.core // 16 * 16
            require(re.search(rf"y=\s*{floor}\.\.\s*{floor+15}\s+FULL\b.*\b(?:obsidian|stone|deepslate)x[1-9]", cubes),
                    f"No natural rock in the Earth's core at Y={floor}..{floor+15}")
        natural = console.batch(*(f"{OW} {test} run say {marker}" for marker, test in tests.items()))
        for marker in tests:
            require("[Server] " + marker in natural, f"Natural terrain check failed: {marker}")
        edits = console.batch(*(f"{OW} run setblock {X} {y} {Z} minecraft:{block}" for y, block in layout.cells.items()))
        for y in layout.cells:
            require(f"Changed the block at {X}, {y}, {Z}" in edits, f"Placement failed at Y={y}")

        # Request a second area while the server is still processing the initial generation queue.
        # A successful command alone cannot prove the completion path ran: require live work too.
        console.batch(f"{OW} run bcc load {X + 320} {layout.crust[1]} {Z} 2 600")
        observed = False
        for attempt in range(4):
            time.sleep(.25)
            started = time.monotonic()
            saved = console.batch("save-all flush")
            elapsed = time.monotonic() - started
            require("Saved the game" in saved, "save-all flush did not succeed")
            print(f"Explicit flush {attempt + 1}: {elapsed:.3f}s", flush=True)
            if re.search(r"Cubic flush completed before snapshot: initial=[1-9]\d*, remaining=0,", saved):
                observed = True
                break
        require(observed, "No nonempty cubic completion queue observed during explicit flush")

    # Check all witnesses after all writes. On the second boot issue no setblock commands.
    checks = console.batch(*(f"{OW} if block {X} {y} {Z} minecraft:{block} run say UG_{y}_{block}"
                             for y, block in layout.cells.items()))
    for y, block in layout.cells.items():
        require(f"[Server] UG_{y}_{block}" in checks, f"Missing or aliased {block} at Y={y}")
    console.batch(f"{OW} run forceload remove {X} {Z}")


def boot(run, phase, args, layout):
    path = run / (phase + ".log")
    print(f"{phase}: starting Forge", flush=True)
    command = [args.java, "-XX:ActiveProcessorCount=2", "-Xmx1800m", "-Dterminal.jline=false",
               "-Dterminal.ansi=false", "-jar", SHIM, "nogui"]
    with path.open("wb") as out, path.open(errors="replace") as log, (run / (phase + ".commands")).open("w") as cmds:
        process = subprocess.Popen(command, cwd=run, stdin=subprocess.PIPE, stdout=out,
                                   stderr=subprocess.STDOUT, text=True)
        console = Console(process, log, cmds, args.timeout)
        try:
            probe(console, phase == "create", layout)
        finally:
            if process.poll() is None:
                try:
                    console.send("stop")
                except BrokenPipeError:
                    pass
                try:
                    process.wait(timeout=90)
                except subprocess.TimeoutExpired:
                    process.kill()
                    process.wait()
            process.stdin.close()
        shutdown = log.read()
        require(process.returncode == 0 and "All dimensions are saved" in shutdown, f"{phase}: unclean shutdown")
        require((run / "ProbeMoon/level.dat").is_file(), "No level.dat was saved")
    print(f"{phase}: FULL cubes, independent markers and clean stop verified", flush=True)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("fixture", type=Path)
    parser.add_argument("--java", default="java")
    parser.add_argument("--timeout", type=int, default=360, help="Seconds per boot, excluding shutdown")
    parser.add_argument("--scale", choices=SCALES, help="Continuum scale, default is the legacy cubic Moon")
    args = parser.parse_args()
    layout = Layout(args.scale)
    run = prepare(args.fixture.resolve(), layout)
    for phase in ("create", "restart"):
        boot(run, phase, args, layout)
    result = {"status": "PASS", "profile": layout.profile, "x": X, "z": Z,
              "markers": layout.markers, "aliases": layout.witnesses}
    if layout.scale:
        result.update(scale=layout.scale, core=layout.core, southVacuum=layout.south, crust=layout.crust)
    (run / "result.json").write_text(json.dumps(result, indent=2) + "\n")
    print("PASS", json.dumps(result))


if __name__ == "__main__":
    try:
        main()
    except (OSError, RuntimeError) as exc:
        sys.exit(f"FAIL: {exc}")
