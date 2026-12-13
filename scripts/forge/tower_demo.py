"""Build the opt-in Minecraft 1.21.1 demonstration. No ticking or load hooks."""
import json
from pathlib import Path
import sys
import zipfile


def build(path):
    entry = [
        'execute unless entity @s[gamemode=creative] run return fail',
        'execute positioned ~ ~ ~26 align xyz unless function sol_demo:clearance run return run tellraw @s {"text":"Дождитесь загрузки чанков. Нужно ровное свободное место к югу (+Z) и основание под колонной.","color":"red"}',
        'execute positioned ~ ~ ~26 align xyz run function sol_demo:place',
        'tellraw @s {"text":"Найдите золотой блок между стеной и колонной на западе (−X). Сломайте его и отойдите от здания.","color":"gold"}',
    ]
    # Every destination must be empty before the first write. Check even the
    # far corners of the footprint, so an unloaded column cannot split a fill.
    checks = ['execute if block ~-12 ~-1 ~ minecraft:air run return fail']
    # The pack must not try to build out past the player ticket boundary.
    # Sample intervals below one chunk in all three directions.
    for x in (-12, -1, 10):
        for z in (-10, 0, 10):
            for y in (0, 10, 20, 30, 40):
                checks.append(f'execute unless loaded ~{x} ~{y} ~{z} run return fail')
    place = []
    cells = set()

    def line(block, x, y, z, right, top, back):
        for i in range(x, right + 1):
            for j in range(y, top + 1):
                for k in range(z, back + 1):
                    assert (i, j, k) not in cells
                    cells.add((i, j, k))
                    checks.append(f'execute unless block ~{i} ~{j} ~{k} minecraft:air run return fail')
        place.append(f'fill ~{x} ~{y} ~{z} ~{right} ~{top} ~{back} minecraft:{block} keep')

    line('bricks', -12, 0, 0, -12, 8, 0)
    line('gold_block', -11, 8, 0, -11, 8, 0)
    for y in range(8, 40, 4):
        line('stone', -10, y, -10, 10, y, 10)
        for side in (-10, 10):
            line('bricks', side, y + 1, -10, side, y + 3, 10)
            line('bricks', -9, y + 1, side, 9, y + 3, side)
    line('spruce_trapdoor', 10, 40, 0, 10, 40, 0)
    assert len(cells) == 5449 + 10
    checks.append('return 1')
    with zipfile.ZipFile(path, 'w', compression=zipfile.ZIP_DEFLATED) as pack:
        pack.writestr('pack.mcmeta', json.dumps({'pack': {
            'pack_format': 48, 'description': 'Ungravity Sol 15 | /function sol_demo:tower'}}))
        for name, commands in [('tower', entry), ('clearance', checks), ('place', place)]:
            pack.writestr('data/sol_demo/function/' + name + '.mcfunction', '\n'.join(commands) + '\n')


if __name__ == '__main__':
    build(Path(sys.argv[1]))
