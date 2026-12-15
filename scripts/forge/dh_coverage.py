"""Measure DH 3.3.4+cubic.1 directly, excluding Cubism, Voxel Horizons and station overlays.

Usage: python3 scripts/forge/dh_coverage.py latest.log [<closed save>/data/DistantHorizons.sqlite]
Use -Ddrmd.horizonProbe=true and -Ddrmd.cubicDhStats=true for a short capture.
The database is optional. Its bounds describe stored sections, not visible distances.
"""
from dataclasses import dataclass, field
from pathlib import Path
import re
import sqlite3
import sys


@dataclass
class Visit:
    eye: str
    samples: int = 0
    hits: list[int] = field(default_factory=lambda: [0, 0, 0])
    losses: list[int] = field(default_factory=lambda: [0, 0, 0])

    def add(self, thresholds):
        self.samples += 1
        for index, pixels in enumerate(thresholds):
            if pixels:
                self.hits[index] += 1
            elif self.hits[index]:
                self.losses[index] += 1


def report_log(path):
    sample = re.compile(r'\[HyRender DH] eye=\(([^)]+)\) pixels=(\d+)/(\d+) forwardMax=(-?\d+)m '
                        r'>=1km=(\d+) >=5km=(\d+) >=10km=(\d+)')
    points = {}
    # A single decaying frame on arrival used to look identical to persistent
    # geometry. Count hits and losses before moving to a new camera location.
    visits = []
    last = None
    with path.open(encoding='utf8', errors='replace') as stream:
        for line in stream:
            if 'BCC to DH ticks=' in line:
                last = line[line.index('BCC to DH ticks='):].strip()
            if m := sample.search(line):
                values = list(map(int, m.groups()[1:]))
                place = points.setdefault(m[1], [0, 0, 0, -1, 0, 0, 0])
                place[0] += 1
                for i, v in enumerate(values, 1):
                    place[i] = max(place[i], v)
                if not visits or visits[-1].eye != m[1]:
                    visits.append(Visit(m[1]))
                visits[-1].add(values[-3:])
    print(last or 'No BCC handoff counters recorded')
    if not points:
        print('No DH depth samples. Coverage unknown.')
        return
    print('Peak counts per camera location. Distances are along the camera forward axis.')
    print('eye  samples  occupied  total  max_m  >=1km  >=5km  >=10km')
    for eye, values in points.items():
        print(eye, *values)
    print('Consecutive visits. Hits/samples and empty samples after first hit, per threshold.')
    print('eye  >=1km  >=5km  >=10km  empty_after_hit_1km  5km  10km')
    for visit in visits:
        print(visit.eye, *(f'{n}/{visit.samples}' for n in visit.hits), *visit.losses)


def report_db(path):
    if any(Path(str(path) + ext).exists() for ext in ('-wal', '-journal')):
        raise SystemExit('Close the game and wait for the DH checkpoint before reading the database.')
    db = sqlite3.connect(path.resolve(strict=True).as_uri() + '?mode=ro&immutable=1', uri=True)
    try:
        print('DH stored cubic LODs. A row can contain empty or partially generated columns.')
        print('level  rows  pending_parent  x_index  y_index  z_index')
        rows = db.execute('''SELECT DetailLevel, COUNT(*), SUM(ApplyToParent != 0),
                          MIN(PosX), MAX(PosX), MIN(PosY), MAX(PosY), MIN(PosZ), MAX(PosZ)
                          FROM FullDataCubic GROUP BY DetailLevel ORDER BY DetailLevel''')
        for level, count, pending, x0, x1, y0, y1, z0, z1 in rows:
            print(level, count, pending, f'{x0}..{x1}', f'{y0}..{y1}', f'{z0}..{z1}')
    finally:
        db.close()


if __name__ == '__main__':
    if len(sys.argv) not in (2, 3):
        raise SystemExit(__doc__)
    report_log(Path(sys.argv[1]))
    if len(sys.argv) == 3:
        report_db(Path(sys.argv[2]))
