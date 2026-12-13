"""Generate Ungravity's infrastructure sprites from integer pixel geometry.

Run with Python 3 and Pillow. Runtime uses only the checked-in Minecraft assets.
"""
from math import cos, sin, radians
from pathlib import Path
import json

from PIL import Image, ImageDraw

ASSETS = Path(__file__).resolve().parents[2] / "src/main/resources/assets/drmd"
DEST = ASSETS / "textures/block"
# Three intensities per circuit. Every silhouette also works in greyscale.
ICE = ("#16637e", "#35dafa", "#ceffff")
SUN = ("#954515", "#ffa62c", "#fff1a4")
OFF = ("#881d2c", "#fa483e", "#ffd593")
ON = ("#087367", "#3ced99", "#ebffde")
ION = ("#49418c", "#aa8aff", "#f6ddff")
INK = "#06111b"
BLACK = "#04070d"
STEEL = "#64798c"
LIGHT = "#b8d1d8"
DARK = "#233344"
HULL = "#435466"
SLATE = "#11202e"
COPPER = "#b87044"


def extent(x, y, r):
    return x-r, y-r, x+r, y+r


def bevel(draw, box, fill, lip=LIGHT, shadow=SLATE):
    x, y, u, v = box
    draw.rectangle(box, fill)
    draw.line([(x, v), (x, y), (u, y)], lip)
    draw.line([(u, y), (u, v), (x, v)], shadow)


def ring(draw, x, y, r, color, width=1):
    draw.ellipse(extent(x, y, r), outline=color, width=width)


def octagon(draw, x, y, r, color):
    k = round(r * .45)
    draw.polygon([(x+dx, y+dy) for dx, dy in ((k,-r),(r,-k),(r,k),(k,r),
                 (-k,r),(-r,k),(-r,-k),(-k,-r))], color)


def casing(d, hue):
    low, med, high = hue
    bevel(d, (1, 1, 62, 62), HULL, STEEL, DARK)
    bevel(d, (4, 4, 59, 59), DARK, SLATE, STEEL)
    for x in (6, 57):
        for y in (6, 57):
            octagon(d, x, y, 5, INK)
            octagon(d, x, y, 4, STEEL)
            bevel(d, extent(x, y, 2), DARK)
            d.line((x-1, y, x+1, y), BLACK)
        for y in (15, 37):
            bevel(d, (x-2, y, x+2, y+11), INK, BLACK, HULL)
            for dy in range(1, 11, 3):
                d.rectangle((x-1, y+dy, x+1, y+dy+1), low)
                d.line((x-1, y+dy, x+1, y+dy), med)
    for y in (2, 55):
        bevel(d, (14, y, 49, y+6), HULL)
        bevel(d, (23, y+1, 40, y+4), low, BLACK, STEEL)
        d.rectangle((25, y+2, 38, y+3), med)
        d.line((26, y+2, 37, y+2), high)
        for x in (16, 19, 44, 47):
            d.line((x, y+1, x-1, y+4), INK, 2)


def monitor(d, hue):
    bevel(d, (8, 9, 55, 53), STEEL, LIGHT, INK)
    bevel(d, (9, 10, 54, 51), DARK)
    bevel(d, (11, 11, 52, 45), BLACK, INK, HULL)
    d.rectangle((12, 12, 51, 44), INK)
    for y in range(13, 45, 3):
        d.line((12, y, 51, y), "#0c2332")
    for x in range(12, 34, 3):
        d.line((x, 47, x, 49), BLACK, 2)
    for x, tint in ((38, COPPER), (43, hue[0]), (48, hue[1])):
        d.rectangle((x, 47, x+2, 49), tint)
        d.line((x, 47, x+2, 47), LIGHT)


def terminal(d, h, frame):
    monitor(d, h)
    # Stepped tower and the signal escaping above it.
    for off in range(4):
        y = 36 - off * 4
        w = 11 - off * 2
        d.polygon([(32-w, y+3), (33-w, y), (31+w, y), (32+w, y+3)], h[1])
        d.line((32, y, 31+w, y), h[2])
        d.line((32, y+3, 32+w, y+3), h[0])
    d.line((32, 18, 32, 39), h[2], 2)
    d.rectangle((19, 40, 45, 41), h[0])
    octagon(d, 32, 18, 2, h[2])
    for i, r in enumerate((5, 9, 13)):
        for angle in (0, 180):
            d.arc(extent(32, 18, r), angle-22, angle+22, h[2 if frame == 4 else 1 if frame >= i+1 else 0], 2)
    for x in (15, 47):
        for y in (28, 31, 34, 37):
            d.line((x, y, x+1, y), h[1 if y >= 37-3*frame else 0])


def lift(d, h, frame):
    monitor(d, h)
    for s in (-1, 1):
        for i in range(2):
            y = 28 + s * (11-5*i)
            for offset in range(3):
                a = y+s*offset
                d.line([(23, a-4*s), (32, a), (41, a-4*s)], h[2 if frame == 2-i else 1])
        x = 32+15*s
        d.line((x, 16, x, 40), h[0], 2)
        d.rectangle((x-1, 26 + (frame-1)*7*s, x+2, 29 + (frame-1)*7*s), h[2])
    d.line((24, 28, 40, 28), h[2 if not frame else 0])


def relay(d, h, _):
    # Open and bridged copper links use different shapes as well as different lights.
    bevel(d, (9, 11, 54, 52), INK, BLACK, STEEL)
    for x in (17, 46):
        bevel(d, (x-5, 14, x+5, 48), HULL)
        for y in (16, 42):
            bevel(d, (x-4, y, x+4, y+4), COPPER, "#ffbe7d", "#6a3829")
        d.rectangle((x-2, 21, x+2, 40), h[0])
        d.line((x, 21, x, 40), h[1], 2)
    y = 34 if h == ON else 19
    d.line((17, 34, 46 if h == ON else 37, y), COPPER, 7)
    d.line((17, 34, 46 if h == ON else 37, y), h[2], 3)
    for x in (17, 46):
        octagon(d, x, 34, 6, BLACK)
        octagon(d, x, 34, 5, COPPER)
        octagon(d, x, 34, 3, h[2])
    if h == ON:
        d.line([(25, 21), (30, 25), (38, 16)], h[1], 3)
    else:
        for i in (0, 1):
            d.line((27, 38+10*i, 37, 48-10*i), h[1], 3)


def control(d, h, frame):
    # Interleaved orbital gyros on the flight computer.
    for r in (19, 13, 7):
        for a in (0, 90, 180, 270):
            k = a + r*5
            d.arc(extent(32, 32, r), k, k+70, h[1 if r != 13 else 2], 3)
    d.polygon([(32, 17), (41, 43), (32, 38), (23, 43)], h[2])
    d.polygon([(32, 29), (36, 37), (32, 35), (28, 37)], h[0])


def instrument(d, h):
    for r, c in ((23, BLACK), (22, STEEL), (21, DARK), (19, INK)):
        octagon(d, 32, 32, r, c)
    for a in range(0, 360, 15):
        ca, sa = cos(radians(a)), sin(radians(a))
        d.line([(32 + round(r*ca), 32+round(r*sa)) for r in (17, 19)], h[0] if a%90 else h[1])


def locator(d, h, frame):
    for r in (5, 10, 15):
        ring(d, 32, 32, r, h[0])
    d.line((32, 15, 32, 49), h[0])
    d.line((15, 32, 49, 32), h[0])
    for angle in range(0, 42, 3):
        a = radians(45*frame-angle)
        d.line((32, 32, 32+round(16*cos(a)), 32+round(16*sin(a))), h[1] if angle else h[2])
    for x, y in ((24, 25), (43, 30), (26, 40)):
        octagon(d, x, y, 2, h[2])


def resonator(d, h, frame):
    for a in (0, 180):
        for r in (8, 13, 18):
            d.arc(extent(32, 32, r), a-48, a+48, h[1], 3)
    for y in (21, 26, 31, 36, 41):
        bevel(d, (28, y, 36, y+3), h[1], h[2], h[0])


def aperture(d, h, frame):
    for a in range(0, 360, 60):
        d.arc(extent(32, 32, 16), a+6, a+52, h[1], 5)
        d.arc(extent(32, 32, 16), a+6, a+52, h[2], 1)
    for r, c in ((10, h[0]), (8, h[1]), (6, h[2]), (3, "#ffffff")):
        octagon(d, 32, 32, r, c)


def reactor(d, h, frame):
    for a in range(30, 390, 120):
        d.pieslice(extent(32, 32, 16), a+15, a+101, h[2])
        d.pieslice(extent(32, 32, 14), a+18, a+98, h[1])
    octagon(d, 32, 32, 8, BLACK)
    octagon(d, 32, 32, 5, h[1])
    octagon(d, 32, 32, 2, h[2])


def dock(d, h, frame):
    ring(d, 32, 32, 15, h[0], 2)
    for i in range(-4, 5):
        d.line((19, 32+i, 45, 32+i), h[1])
        d.line((32+i, 19, 32+i, 45), h[1])
    d.rectangle((30, 21, 34, 43), h[2])
    d.rectangle((21, 30, 43, 34), h[2])


def checkpoint(d, h, frame):
    d.polygon([(19, 22), (32, 18), (45, 22), (42, 37), (32, 46), (22, 37)], h[1])
    d.polygon([(22, 24), (32, 21), (42, 24), (39, 36), (32, 42), (25, 36)], h[0])
    d.line([(25, 30), (31, 35), (39, 26)], h[2], 4)


def beacon(d, h, frame):
    for r in (12, 17):
        d.line([(32, 32-r), (32+r, 32), (32, 32+r), (32-r, 32), (32, 32-r)], h[1], 2)
    octagon(d, 32, 32, 6, h[2])


def herald(d, h, frame):
    for s in (-1, 1):
        for y in (24, 29, 34):
            d.line((32+6*s, y, 32+(15-(y-24)//2)*s, y-4), h[1], 3)
    d.polygon([(27, 21), (32, 18), (37, 21), (35, 40), (32, 47), (29, 40)], h[2])
    d.line((32, 22, 32, 37), h[0], 2)


def hatch(d, h, frame):
    for x in (10, 33):
        bevel(d, (x, 10, x+20, 53), HULL)
        bevel(d, (x+3, 13, x+17, 50), DARK, SLATE, STEEL)
        for y in (15, 41):
            for i in range(3):
                d.line((x+5+4*i, y, x+3+4*i, y+6), h[1], 2)
        bevel(d, (x+1, 26, x+19, 36), STEEL)
    octagon(d, 32, 31, 10, BLACK)
    octagon(d, 32, 31, 8, COPPER)
    ring(d, 32, 31, 7, h[2], 2)
    d.rectangle((29, 29, 35, 33), INK)


# Existing terminal and lift frame cadence stays unchanged.
PANELS = {
    "babel_terminal": (terminal, ICE, 5),
    "babel_lift": (lift, SUN, 3),
    "babel_relay_off": (relay, OFF, 1),
    "babel_relay_on": (relay, ON, 1),
    "locator_panel": (locator, ON, 8),
    "locator_core": (aperture, ICE, 1),
    "locator_resonator": (resonator, ION, 1),
    "ship_control_core": (control, ICE, 1),
    "checkpoint": (checkpoint, ON, 1),
    "dock": (dock, ICE, 1),
    "nav_node": (beacon, SUN, 1),
    "enclave_herald": (herald, SUN, 1),
    "hermetic_gate": (hatch, SUN, 1),
    "unstable_reactor": (reactor, OFF, 1),
}


def panel(draw, shape, h, frame):
    casing(draw, h)
    if shape not in (terminal, lift, relay, hatch):
        instrument(draw, h)
    shape(draw, h, frame)


def cap(draw, shape, h):
    casing(draw, h)
    for y in (12, 45):
        bevel(draw, (12, y, 51, y+6), DARK, INK, STEEL)
        for x in range(14, 50, 3):
            draw.line((x, y+1, x-1, y+4), BLACK, 2)
    if shape == lift:
        for sign in (-1, 1):
            for k in (5, 9):
                y = 32 + sign*k
                draw.line([(24, y-3*sign), (32, y), (40, y-3*sign)], h[1], 3)
    else:
        for r in (7, 11):
            ring(draw, 32, 32, r, h[1], 2)
        octagon(draw, 32, 32, 4, h[2])
    for x in (13, 44):
        bevel(draw, (x, 22, x+6, 41), h[0], h[1], INK)
        for y in range(24, 40, 4):
            draw.rectangle((x+2, y, x+4, y+1), h[2])


def chassis(draw, h):
    for x in range(0, 64, 4):
        bevel(draw, (x, 0, x+3, 63), HULL, STEEL, SLATE)
        for y in (6, 51):
            bevel(draw, (x, y, x+3, y+6), STEEL, LIGHT, INK)
        draw.line((x+1, 17, x+1, 46), h[1])
        draw.line((x+2, 17, x+2, 46), h[0])


def sprite(name, size, painter):
    sheet = Image.new("RGB", (64, size*64), INK)
    for frame in range(size):
        face = Image.new("RGB", (64, 64), INK)
        painter(ImageDraw.Draw(face), frame)
        sheet.paste(face, (0, 64*frame))
    sheet.save(DEST / (name+".png"), optimize=True)


def generate():
    for name, (shape, h, n) in PANELS.items():
        sprite(name, n, lambda d, f: panel(d, shape, h, f))
        if name in ("babel_terminal", "babel_lift"):
            sprite(name+"_top", 1, lambda d, f: cap(d, shape, h))
        if name.startswith("babel_"):
            sprite(name+"_rail", 1, lambda d, f: chassis(d, h))
    (DEST/"locator_panel.png.mcmeta").write_text(
        json.dumps({"animation":{"frametime":4}}, indent=2)+"\n", encoding="utf-8")


if __name__ == "__main__":
    generate()
