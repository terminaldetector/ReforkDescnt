import { summary } from '../world/detail.js'
import { Body, patch, palette } from '../world/grid.js'
import { add, sub, mul, rot, cross, O, X, Y, Z } from '../world/math.js'
const dirs = [X, Y, Z, ...[X, Y, Z].map((a) => mul(a, -1))]
const packCell = ([x, y, z]) => x + 256 * y + 65536 * z
// Search the occupied frontier of a cut. Never flood the entire planet.
// If an exploration reaches its budget it stays anchored. Dynamic bodies
// retain their largest component even when every component is small.
export function fracture(b, cut, capacity) {
  const found = [],
    dust = [],
    seen = new Set(),
    parts = []
  if (capacity <= 0 || !cut.length) return { found, dust }
  const maxSize = b.fixed ? 1536 : 4096
  let budget = 32000,
    hasRoot = false
  const original = cut.length
  outer: for (let j = 0; j < original; j++) {
    const origin = cut[j]
    if (b.get(...origin.slice(0, 3))) continue
    for (const step of dirs) {
      const start = add(origin, step)
      if (!b.get(...start) || seen.has(packCell(start))) continue
      const queue = [start],
        group = new Set([packCell(start)])
      let anchored = false,
        mass = 0
      for (let i = 0; i < queue.length; i++) {
        if (queue.length > maxSize || --budget < 0) {
          anchored = true
          break
        }
        const cell = queue[i]
        mass += b.nodes ? summary(b.tree(...cell), palette).density : palette[b.get(...cell)][3]
        for (const dir of dirs) {
          const n = add(cell, dir),
            k = packCell(n)
          if (group.has(k) || !b.get(...n)) continue
          if (seen.has(k)) {
            anchored = true
            break
          }
          group.add(k)
          queue.push(n)
        }
        if (anchored) break
      }
      for (const k of group) seen.add(k)
      if (anchored) hasRoot = true
      else parts.push({ queue, mass })
      if (budget <= 0) break outer
    }
  }
  parts.sort((a, b) => b.mass - a.mass)
  if (!hasRoot && parts.length && (!b.fixed || parts[0].mass * b.s ** 3 >= b.mass * 0.45)) parts.shift()
  for (const { queue } of parts) {
    if (found.length >= capacity) break
    const pivot = mul(queue.reduce(add, O), 1 / queue.length).map(Math.round)
    const part = new Body('debris', b.world(pivot), b.s, b.q)
    part.name = 'Обломок'
    part.v = add(add(b.v, cross(b.w, sub(part.p, b.p))), rot(b.q, [0.23, 0.52, -0.7]))
    part.w = add(b.w, [0.41, 0.2, -0.18])
    for (const p of queue) part.set(...sub(p, pivot), b.tree(...p))
    if (part.revision !== queue.length) continue
    cut.unshift(
      ...patch(
        b,
        queue.map((p) => [...p, 0]),
      ),
    )
    if (queue.length < 4) dust.push(part.p)
    else found.push(part)
  }
  return { found, dust }
}
