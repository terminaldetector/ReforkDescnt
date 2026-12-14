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
    components: world.components || {},
    seed: world.seed,
    objects: world.bodies
      .filter((b) => !b.projectile)
      .map((b) => {
        const { chunks, dirty, changed, lo, hi, mass, nodes, revision, ...state } = b
        // Scheduling timestamps are relative to one Game clock, not the save slot.
        delete state.nextPlan
        return {
          state,
          delta: Array.from(b.baseId != null ? changed : chunks.keys(), (k) => [
            k,
            encode(chunks.get(k)?.data),
            chunks.get(k)?.trees?.size ? [...chunks.get(k).trees] : null,
          ]),
        }
      }),
  })
}
export function restore(factory, str) {
  const { format, seed, objects, components } = JSON.parse(str)
  if (format !== 1) throw Error('Формат сохранения')
  const world = factory(seed),
    originals = world.bodies
  world.components = components || {}
  world.bodies = objects.map(({ state, delta }) => {
    const b = Object.assign(
      originals.find((x) => state.baseId != null && x.baseId === state.baseId) || new Body(state.kind),
      state,
    )
    delete b.nextPlan
    for (const [k, runs, detail] of delta) {
      let i = 0
      const [x, y, z] = base(k)
      for (const run of runs.length ? runs : [4096 * 256]) {
        const end = i + (run >> 8)
        for (; i < end; i++) b.set(x + (i & 15), y + ((i >> 4) & 15), z + (i >> 8), run & 255, true)
      }
      for (const [j, tree] of detail || []) b.set(x + (j & 15), y + ((j >> 4) & 15), z + (j >> 8), tree, true)
      b.changed.add(k)
    }
    return b
  })
  return world
}
