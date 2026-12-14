"""Compare two isolated flightcheck captures. Timing units are ms, distances are blocks."""
import argparse
import csv
from math import ceil, dist, isfinite
from statistics import median


def expected_stick(tick):
    t = tick - 20
    if not 0 <= t < 320 or t % 40 >= 28:
        return 0
    return (1, -1, -2, 2)[t // 40 % 4]


def load(path):
    timings = {key: [] for key in ("client", "server", "frame")}
    positions = []
    with open(path, newline="", encoding="utf-8") as source:
        for row in csv.DictReader(source):
            key, index = row["event"], int(row["index"])
            duration = int(row["duration_ns"])
            if index != len(timings[key]) or duration <= 0:
                raise ValueError(f"{path} invalid timing {key} {index}")
            timings[key].append(duration / 1_000_000)
            if key == "client":
                point = tuple(float(row[axis]) for axis in "xyz")
                if not all(map(isfinite, point)) or int(row["input"]) != expected_stick(index):
                    raise ValueError(f"{path} unexpected input or position at tick {index}")
                positions.append(point)
    if len(positions) != 360 or not all(timings.values()):
        raise ValueError(f"{path} incomplete capture")
    if max(dist(positions[0], point) for point in positions) < 1:
        raise ValueError(f"{path} flight did not start")
    return timings, positions


def describe(values):
    values = sorted(values)
    p95 = values[ceil(.95 * len(values)) - 1]
    slow = sum(t > 50 for t in values)
    return (f"n={len(values)} median={median(values):.3f} p95={p95:.3f} "
            f"max={values[-1]:.3f} over50={slow}")


def compare(before, after):
    a, route_a = load(before)
    b, route_b = load(after)
    if dist(route_a[0], route_b[0]) > .05:
        raise ValueError("Starting positions differ by more than 0.05 block")
    print("360 matching client commands. Tick work and frame intervals in ms")
    for key in a:
        print(key, "before", describe(a[key]))
        print(key, "after ", describe(b[key]))
    deltas = [dist(x, y) for x, y in zip(route_a, route_b)]
    for name, route in [("before", route_a), ("after", route_b)]:
        steps = [dist(x, y) for x, y in zip(route, route[1:])]
        print(f"{name} total={sum(steps):.3f} longest_step={max(steps):.3f} first_burn={steps[19]:.4f}")
    print(f"Position differences in blocks: median={median(deltas):.3f} "
          f"max={max(deltas):.3f} finish={deltas[-1]:.3f}")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("before")
    parser.add_argument("after")
    args = parser.parse_args()
    compare(args.before, args.after)
