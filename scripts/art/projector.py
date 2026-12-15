"""Generate the native projector's bevel, light rails and animated fallback aperture."""
from pathlib import Path
import json, math
from PIL import Image

ASSET = Path(__file__).resolve().parents[2] / "src/main/resources/assets/drmd"
SIZE, FRAMES = 128, 6


def sprite(name, tint, linked):
    img = Image.new("RGB", (SIZE, SIZE * FRAMES))
    pixels = img.load()
    for t in range(FRAMES):
        phase = 2 * math.pi * t / FRAMES
        for y in range(SIZE):
            for x in range(SIZE):
                u, v = abs(x - 63.5), abs(y - 63.5)
                depth, side = int(63.5 - max(u, v)), int(min(u, v))
                # Two bright rails stay visible around the 3.75-block live view.
                if depth < 4:
                    light = (.44, 1., 1., .79)[depth]
                    white = (.02, .4, .88, .03)[depth]
                    if side in (48, 49, 54, 55) or side < 3:
                        white, light = .95, 1.
                    elif side in (7, 8, 43, 44):
                        white, light = .0, .44
                    white *= .86 + .14 * math.cos(phase - side * .18)
                else:
                    # Perspective ribs in the fallback view still convey pair state
                    # when the client cannot see the remote side of the link.
                    glow = math.exp(-(depth - 4) * .17)
                    ring = math.log(1 + max(u, v)) * 29 + phase
                    ripple = (.5 + .5 * math.cos(ring)) ** 8
                    light = .07 + .62 * glow
                    if linked:
                        light += .09 + .21 * ripple + .08 * (side < 1)
                    elif 21 <= depth <= 22 and side < 6 or side == 0 and depth < 13:
                        light += .31
                    white = .03 + .04 * glow
                pixels[x, y + t * SIZE] = tuple(min(255, int(light * (c + (255 - c) * white))) for c in tint)
    path = ASSET / "textures/block" / (name + ".png")
    img.save(path, compress_level=9)
    path.with_suffix(".png.mcmeta").write_text('{"animation":{"frametime":3,"interpolate":true}}\n')


def model(name):
    texture = "drmd:block/" + name
    faces = {face: {"texture": "#panel", "uv": [0, 0, 16, 16 if face in ("north", "south") else .5]}
             for face in ("north", "south", "east", "west", "up", "down")}
    return {"parent": "minecraft:block/block", "ambientocclusion": False,
            "textures": {"panel": texture, "particle": texture},
            "elements": [{"from": [0, 0, 15], "to": [16, 16, 16], "shade": False, "faces": faces}]}


if __name__ == "__main__":
    for channel, tint in (("blue", (12, 157, 255)), ("orange", (255, 63, 12))):
        for linked in (False, True):
            name = "portal_panel_" + ("linked_" if linked else "") + channel
            sprite(name, tint, linked)
            (ASSET / "models/block" / (name + ".json")).write_text(json.dumps(model(name), indent=2) + "\n")
