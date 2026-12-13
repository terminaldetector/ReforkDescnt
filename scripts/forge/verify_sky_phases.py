"""Compare the left/right brightness of each disc against its own new moon.
Use the clear 854x480 SkyPhaseRoute fixture, at 48 and 109 degrees respectively.
Usage: python3 scripts/forge/verify_sky_phases.py sky-phase-frames (requires Pillow)
"""
from pathlib import Path
from PIL import Image, ImageStat
import sys


def measure(frames):
    result = {}
    # Fixed rectangles inside the apparent silhouette, extending into the crescents.
    for view, x, y, halfwidth, halfheight in (
            ('ground', 427, 210, 61, 20), ('orbit', 426, 209, 242, 53)):
        scores = []
        for phase in range(8):
            with Image.open(frames / f'{view}-day-{phase}.png') as im:
                if im.size != (854, 480):
                    raise ValueError('Expected 854x480 captures')
                gray = im.convert('L')
                halves = [(x-halfwidth, x), (x, x+halfwidth)]
                scores.append([round(ImageStat.Stat(gray.crop((a, y-halfheight, b, y+halfheight))).mean[0], 2)
                               for a,b in halves])
        result[view] = scores
        print(view, scores)
    return result


def verify(result):
    for view, scores in result.items():
        total = [sum(pair) for pair in scores]
        for seq in ((0,1,2,3,4),(0,7,6,5,4)):
            for i,j in zip(seq,seq[1:]):
                if total[i] <= total[j] + 2:
                    raise ValueError(f'{view} phases {i}, {j} have collapsed or reversed')
        for i in (2,3,5,6):
            left,right = scores[i]
            if (1 if i<4 else -1) * (left-right) < 2:
                raise ValueError(f'{view} phase {i} has wrong orientation')


if __name__=='__main__':
    verify(measure(Path(sys.argv[1])))
