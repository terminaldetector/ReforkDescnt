import { palette, base } from '../world/grid.js'
import { add, sub, len, mul } from '../world/math.js'
const colors = palette.map(([_, s, h, d, e]) =>
  e ? [0, 2, 4].map((i) => parseInt(s.slice(i, i + 2), 16) / 255) : null,
)
// Rebuild the emissive clusters only for dirty pages. Store positions in local space.
export function sources(chunk, k) {
  if (!chunk) return []
  const clusters = new Map(),
    a = base(k)
  for (let i = 0; i < 4096; i++) {
    const m = chunk.data[i]
    if (!colors[m]) continue
    const id = m * 8 + ((i >> 3) & 1) + 2 * ((i >> 7) & 1) + 4 * ((i >> 11) & 1)
    if (!clusters.has(id)) clusters.set(id, { sum: [0, 0, 0], n: 0, color: colors[m] })
    const c = clusters.get(id)
    c.sum = add(c.sum, [(i & 15) + 0.5, ((i >> 4) & 15) + 0.5, (i >> 8) + 0.5])
    c.n++
  }
  return [...clusters.values()].map((c) => ({ ...c, p: add(a, mul(c.sum, 1 / c.n)) }))
}
export function lighting(tables, eye, gates) {
  const lights = []
  for (const [b, t] of tables)
    for (const cluster of t.lights.values())
      for (const c of cluster) {
        const p = b.world(c.p),
          dist = Math.min(len(sub(p, eye)), ...gates.map((g) => len(sub(p, g.p)) + 3))
        const radius = Math.min(8, 1.7 + b.s * Math.sqrt(c.n) * 1.95)
        if (dist < 45) lights.push({ p: sub(p, eye), radius, color: c.color, score: dist / radius })
      }
  return lights.sort((a, b) => a.score - b.score).slice(0, 16)
}
