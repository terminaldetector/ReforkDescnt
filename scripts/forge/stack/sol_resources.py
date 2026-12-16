"""Build the three optional Sol 33 themes for the current 1.21.1 client offline.

sol_assets holds only the original alternate artwork and Workshop geometry.
Animations, light masks and texture references come from the current mod.
Pillow is needed at packaging time only.
"""
from io import BytesIO
import json
from pathlib import Path
from zipfile import ZipFile, ZipInfo, ZIP_DEFLATED

from PIL import Image


HERE = Path(__file__).resolve().parent
ART = HERE / "sol_assets"
BASE = HERE.parents[2] / "src/main/resources"
BLOCKS = "assets/drmd/textures/block/"
HERALD = "assets/drmd/models/block/enclave_herald.json"
DESCRIPTIONS = {
    "Aurora": "Ungravity · Полярное сияние / Aurora · Подпространство",
    "Brass": "Ungravity · Латунь / Brass · Babel, станции и терминалы",
    "Workshop": "Ungravity Sol · Workshop / Терминал глашатая",
}


def _json(value):
    return json.dumps(value, ensure_ascii=False, indent=2).encode("utf-8")


def _textures(theme, icon, count):
    folder = ART / theme
    tiles = sorted(folder.glob("*.png"))
    if len(tiles) != count:
        raise ValueError(f"Incomplete Sol {theme} artwork")
    # The old Aurora pack.png was a vertical animation strip. Use a square tile.
    files = {"pack.png": (folder / icon).read_bytes()}
    for tile in tiles:
        name = BLOCKS + tile.name
        files[name] = tile.read_bytes()
        with Image.open(tile) as source, Image.open(BASE / name) as base:
            if source.size != base.size:
                raise ValueError(f"Texture layout changed for {name}")
            diffuse = source.convert("RGBA")
        animation = BASE / (name + ".mcmeta")
        if animation.is_file():
            files[name + ".mcmeta"] = animation.read_bytes()
        elif diffuse.height != diffuse.width:
            raise ValueError(f"Missing frame timing for {name}")

        glow = BLOCKS + "emissive/" + tile.name
        if not (BASE / glow).exists():
            # The current translucent glass and dark grids have no overlay pass.
            if tile.stem in ("subspace_glass", "subspace_dark"):
                continue
            raise ValueError(f"Missing emissive mask for {name}")
        with Image.open(BASE / glow) as mask:
            if mask.size != diffuse.size:
                raise ValueError(f"Emissive layout changed for {name}")
            # Retain only the emitting pixels, in the theme's own palette.
            lit = Image.new("RGBA", diffuse.size)
            lit.paste(diffuse, mask=mask.convert("RGBA").getchannel("A"))
        buf = BytesIO()
        lit.save(buf, format="PNG")
        files[glow] = buf.getvalue()
        if animation.is_file():
            files[glow + ".mcmeta"] = files[name + ".mcmeta"]
    return files


def _workshop():
    folder = ART / "Workshop"
    model = json.loads((folder / "enclave_herald.json").read_bytes())
    textures = model["textures"]
    for key in ("display", "light"):
        textures[key + "_glow"] = textures[key].replace("drmd:block/", "drmd:block/emissive/")
    for ref in textures.values():
        if ref.startswith("drmd:block/") and not (BASE / (BLOCKS + ref.split("/", 1)[1] + ".png")).is_file():
            raise ValueError(f"Missing Workshop texture {ref}")

    # Offset each overlay just along its normal so even implicit strip UVs stay
    # aligned. Only masked pixels are fullbright. The original housing stays lit normally.
    overlays = []
    normals = ("west", "east", "down", "up", "north", "south")
    for element in model["elements"]:
        for side, face in element["faces"].items():
            if face["texture"] not in ("#display", "#light"):
                continue
            axis, positive = divmod(normals.index(side), 2)
            shell = {key: list(element[key]) for key in ("from", "to")}
            shell["to" if positive else "from"][axis] += (1 if positive else -1) / 16
            shell["shade"] = False
            shell["faces"] = {side: {
                **face, "texture": face["texture"] + "_glow",
                "neoforge_data": {"block_light": 15, "sky_light": 15, "ambient_occlusion": False},
            }}
            overlays.append(shell)
    model["elements"].extend(overlays)
    return {"pack.png": (folder / "pack.png").read_bytes(), HERALD: _json(model)}


def _archive(theme, files):
    files["pack.mcmeta"] = _json({"pack": {"pack_format": 34, "description": DESCRIPTIONS[theme]}})
    data = BytesIO()
    with ZipFile(data, "w") as archive:
        for path, content in sorted(files.items()):
            # Fixed timestamp for reproducible offline builds.
            archive.writestr(ZipInfo(path), content, compress_type=ZIP_DEFLATED)
    with ZipFile(data) as archive:
        if archive.testzip() or json.loads(archive.read("pack.mcmeta"))["pack"]["pack_format"] != 34:
            raise ValueError(f"Invalid Sol {theme} pack")
    return data.getvalue()


def packs():
    """Return client resource packs as relative modpack paths and archive bytes."""
    return {
        "resourcepacks/Ungravity-Aurora.zip": _archive("Aurora", _textures("Aurora", "subspace_cyan.png", 10)),
        "resourcepacks/Ungravity-Brass.zip": _archive("Brass", _textures("Brass", "ship_control_core.png", 20)),
        "resourcepacks/Ungravity-Workshop.zip": _archive("Workshop", _workshop()),
    }
