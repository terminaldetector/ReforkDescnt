import { Body, base } from './grid.js'
// RLE of edited chunks only, including tombstones for emptied base chunks.
function encode(data) {
  if (!data) return []
  const runs = []
  for (let i = 0; i < 4096; ) {
    let j = i + 1
    while (j < 4096 && data[j] === data[i]) j++
    runs.push((j - i) * 256 + data[i])
    i = j
  }
  return runs
}
export function save(world) {
  return JSON.stringify({
    format: 1,
    seed: world.seed,
    objects: world.bodies.map((b) => {
      const { chunks, dirty, changed, lo, hi, mass, revision, ...state } = b
      return {
        state,
        delta: Array.from(b.baseId != null ? changed : chunks.keys(), (k) => [
          k,
          encode(chunks.get(k)?.data),
        ]),
      }
    }),
  })
}
export function restore(factory, str) {
  const { format, seed, objects } = JSON.parse(str)
  if (format !== 1) throw Error('Формат сохранения')
  const world = factory(seed),
    originals = world.bodies
  world.bodies = objects.map(({ state, delta }) => {
    const b = Object.assign(
      originals.find((x) => state.baseId != null && x.baseId === state.baseId) || new Body(state.kind),
      state,
    )
    for (const [k, runs] of delta) {
      let i = 0
      const [x, y, z] = base(k)
      for (const run of runs.length ? runs : [4096 * 256]) {
        const end = i + (run >> 8)
        for (; i < end; i++) b.set(x + (i & 15), y + ((i >> 4) & 15), z + (i >> 8), run & 255, true)
      }
      b.changed.add(k)
    }
    return b
  })
  return world
}
