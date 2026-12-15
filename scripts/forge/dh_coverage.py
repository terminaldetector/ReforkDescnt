"""Measure DH 3.3.4+cubic.1 directly, excluding Cubism, Voxel Horizons and station overlays.

Usage: python3 scripts/forge/dh_coverage.py [--flight] latest.log [<closed save>/data/DistantHorizons.sqlite]
Use -Ddrmd.horizonProbe=true and -Ddrmd.cubicDhStats=true for a short capture.
--flight groups consecutive readings within 32 blocks of each stop's initial eye.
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


@dataclass
class Stop:
    eye: tuple[float, float, float]
    start: str
    last: str = '-'
    first_hit: str = '-'
    samples: int = 0
    hits: int = 0
    peak: int = 0
    depth: int = -1
    gaps: int = 0

    def add(self, stamp, occupied, depth):
        self.last = stamp
        self.samples += 1
        if occupied:
            if not self.hits:
                self.first_hit = stamp
            self.hits += 1
            self.peak = max(self.peak, occupied)
            self.depth = max(self.depth, depth)
        elif self.hits:
            self.gaps += 1


def report_log(path, flight=False):
    sample = re.compile(r'\[HyRender DH] eye=\(([^)]+)\) pixels=(\d+)/(\d+) forwardMax=(-?\d+)m '
                        r'>=1km=(\d+) >=5km=(\d+) >=10km=(\d+)')
    points = {}
    # A single decaying frame on arrival used to look identical to persistent
    # geometry. Count hits and losses before moving to a new camera location.
    visits = []
    stops = []
    clock = re.compile(r'\[(?:[^\]\n]+ )?(\d\d:\d\d:\d\d)(?:[.,]\d+)?\]')
    last = None
    with path.open(encoding='utf8', errors='replace') as stream:
        for line in stream:
            if 'BCC to DH ticks=' in line:
                last = line[line.index('BCC to DH ticks='):].strip()
            if m := sample.search(line):
                values = list(map(int, m.groups()[1:]))
                if flight:
                    # Group by the initial position, never the preceding one. Otherwise
                    # an entire slow ascent would collapse into a single observation.
                    eye = tuple(map(float, m[1].split(',')))
                    match = clock.search(line)
                    stamp = match[1] if match else '?'
                    if not stops or sum((a-b)**2 for a,b in zip(eye, stops[-1].eye)) > 32**2:
                        stops.append(Stop(eye, stamp))
                    stops[-1].add(stamp, values[0], values[2])
                    continue
                place = points.setdefault(m[1], [0, 0, 0, -1, 0, 0, 0])
                place[0] += 1
                for i, v in enumerate(values, 1):
                    place[i] = max(place[i], v)
                if not visits or visits[-1].eye != m[1]:
                    visits.append(Visit(m[1]))
                visits[-1].add(values[-3:])
    print(last or 'No BCC handoff counters recorded')
    if stops:
        print('DH depth only. Times are sampled frames. Gaps count empty readings after a hit.')
        print('first_sample  last_sample  eye_xyz  hits  first_hit  gaps  peak_pixels  forward_max_m')
        for stop in stops:
            xyz = ','.join(f'{v:g}' for v in stop.eye)
            print(stop.start, stop.last, xyz, f'{stop.hits}/{stop.samples}', stop.first_hit,
                  stop.gaps, stop.peak, stop.depth if stop.depth >= 0 else '-')
        return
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
    args = sys.argv[1:]
    flight = args[:1] == ['--flight']
    if flight:
        args.pop(0)
    if len(args) not in (1, 2):
        raise SystemExit(__doc__)
    report_log(Path(args[0]), flight)
    if len(args) == 2:
        report_db(Path(args[1]))
