"""Optional four-sided workshop contact model. Uses the active pack's Sol textures."""
import json
from pathlib import Path
import sys
from zipfile import ZipFile, ZIP_DEFLATED

FACES = ('west', 'down', 'north', 'east', 'up', 'south')


def model():
    parts = []

    def box(a, b, texture, omit=(), panels=False):
        faces = {}
        for i, side in enumerate(FACES):
            if side in omit:
                continue
            face = {'texture': '#' + texture}
            if panels:
                face['uv'] = [0, 0, 16, 16]
            if (a + b)[i] == (0 if i < 3 else 16):
                face['cullface'] = side
            faces[side] = face
        parts.append({'from': a, 'to': b, 'faces': faces})

    # Set the displays behind the posts. Keep the bottom and lid flush with adjoining blocks.
    box([0, 0, 0], [16, 1, 16], 'cap')
    box([0, 15, 0], [16, 16, 16], 'cap')
    box([1, 3, 1], [15, 14, 15], 'display', ('up', 'down'), panels=True)
    box([0.5, 14, 0.5], [15.5, 15, 15.5], 'light', ('up',))
    box([0.5, 1, 0.5], [15.5, 3, 15.5], 'vent', ('down',))
    # Split each post at the collar heights to avoid coplanar caps inside the housing.
    for x in (0, 14):
        for z in (0, 14):
            box([x, 3, z], [x+2, 14, z+2], 'rail', ('down', 'up'))
    return {
        'parent': 'minecraft:block/block',
        'textures': {'particle': '#display', 'display': 'drmd:block/enclave_herald',
                     'rail': 'drmd:block/babel_terminal_rail', 'cap': 'drmd:block/babel_terminal_top',
                     'light': 'drmd:block/subspace_cyan', 'vent': 'drmd:block/babel_relay_off_rail'},
        'elements': parts
    }


if __name__ == '__main__':
    assets = Path(__file__).resolve().parents[2] / 'src/main/resources/assets/drmd'
    with ZipFile(sys.argv[1], 'w', ZIP_DEFLATED) as pack:
        pack.writestr('pack.mcmeta', json.dumps({'pack': {'pack_format': 34,
                      'description': 'Ungravity Sol · Workshop / Терминал глашатая'}}, ensure_ascii=False))
        pack.write(assets / 'textures/block/enclave_herald.png', 'pack.png')
        pack.writestr('assets/drmd/models/block/enclave_herald.json', json.dumps(model(), indent=2))
