"""Merge Forge/Mojang and Yarn on the obfuscated class + member + descriptor."""
import re
import sys
import zipfile
from pathlib import Path


def join(tsrg, tiny, output):
    def descriptor(mapping, value):
        return re.sub(r'L([^;]+);', lambda m: 'L' + mapping.get(m[1], m[1]) + ';', value)

    classes, names = {}, {}
    for line in tiny.read_text().splitlines()[1:]:
        fields = line.split('\t')
        if fields[0] == 'c':
            owner = fields[1]
            classes[owner] = fields[-1]
        elif fields[1] in ('m', 'f'):
            names[owner, fields[3], fields[2]] = fields[-1]

    lines = tsrg.read_text().splitlines()[1:]
    obf = dict(line.split() for line in lines if not line.startswith('\t'))
    with output.open('w') as out:
        print('tiny\t2\t0\tmoj\tnamed', file=out)
        for line in lines:
            if not line.startswith('\t'):
                moj, owner = line.split()
                print('c', moj, classes.get(owner, owner), sep='\t', file=out)
            else:
                moj, desc, raw = line.split()
                name = names.get((owner, raw, descriptor(obf, desc)), moj)
                if name != moj:
                    print('', 'm' if desc.startswith('(') else 'f', desc, moj, name, sep='\t', file=out)


def access(universal, csvjar, extra, target):
    with zipfile.ZipFile(csvjar) as z:
        symbols = {}
        for name in ('methods.csv', 'fields.csv'):
            for line in z.read(name).decode().splitlines()[1:]:
                src, dst, *_ = line.split(',')
                symbols[src] = dst
    with zipfile.ZipFile(universal) as z:
        rules = z.read('META-INF/accesstransformer.cfg').decode() + '\n' + extra.read_text()
    rules = re.sub(r'\b[fm]_\d+_\b', lambda m: symbols.get(m[0], m[0]), rules)
    target.write_text(''.join(' '.join(l.split('#')[0].split())+'\n' for l in rules.splitlines() if l.split('#')[0].strip()))


if __name__ == '__main__':
    join(*map(Path, sys.argv[1:4]))
    access(*map(Path, sys.argv[4:]))
