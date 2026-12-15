"""Generate a ribbed industrial prop from vanilla material tiles."""
from pathlib import Path
import json

root = Path(__file__).resolve().parents[2] / "src/main/resources"
assets = root / "assets/drmd"
data = root / "data/drmd"
name = "blast_barrel"


def write(path, value):
    path.write_text(json.dumps(value, ensure_ascii=False, indent=2) + "\n")


parts = []
def box(low, high, material, lit=False):
    face = {"texture": "#" + material}
    if lit:
        face["neoforge_data"] = {"block_light": 15, "sky_light": 15}
    parts.append({"from": low, "to": high, "shade": not lit,
                  "faces": {side: face for side in ("north", "east", "south", "west", "up", "down")}})


box([2, .5, 1], [14, 15.5, 15], "shell")
box([1, .5, 2], [15, 15.5, 14], "shell")
for y in (0, 3, 12, 15):
    box([1, y, 0], [15, y+1, 16], "rim")
    box([0, y, 1], [16, y+1, 15], "rim")
for x in (1, 13):
    for z in (1, 13):
        box([x, 1, z], [x+2, 15, z+2], "frame")
box([4, 5, .75], [12, 11, 15.25], "rim")
box([.75, 5, 4], [15.25, 11, 12], "rim")
for y, width in ((6, 1), (7.5, 1), (8.5, 2), (9.5, 3)):
    box([8-width, y, .5], [8+width, y+1, 15.5], "spark", True)
    box([.5, y, 8-width], [15.5, y+1, 8+width], "spark", True)
box([4, 15.5, 4], [12, 15.8, 12], "frame")
box([6, 15.8, 6], [10, 16, 10], "spark", True)
model = "drmd:block/" + name
write(assets / f"models/block/{name}.json", {
    "parent": "minecraft:block/block",
    "textures": {"particle": "#shell", "shell": "minecraft:block/red_concrete",
                 "rim": "minecraft:block/polished_blackstone", "frame": "minecraft:block/cut_copper",
                 "spark": "minecraft:block/shroomlight"},
    "elements": parts})
write(assets / f"models/item/{name}.json", {"parent": model})
write(assets / f"blockstates/{name}.json", {"variants": {"": {"model": model}}})
write(data / f"recipe/{name}.json", {
    "type":"minecraft:crafting_shaped", "category":"redstone", "pattern":[" C ", "RER", " C "],
    "key":{k:{"item":"minecraft:"+v} for k,v in {"C":"copper_ingot", "R":"redstone", "E":"ender_pearl"}.items()},
    "result":{"id":"drmd:"+name, "count":2}})
write(data / f"loot_table/blocks/{name}.json", {
    "type":"minecraft:block", "pools":[{"rolls":1, "entries":[{"type":"minecraft:item","name":"drmd:"+name}],
    "conditions":[{"condition":"minecraft:survives_explosion"}]}]})
