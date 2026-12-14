import { Body, patch, valid } from '../world/grid.js'
import { add, sub, mul, rot, O, X, Y, Z } from '../world/math.js'
const dirs = [X, Y, Z, ...[X, Y, Z].map((a) => mul(a, -1))]
// Explore only bounded components adjacent to the cut. A large connected component stays put.
export function fracture(b, cut, capacity) {
  const found = [],
    seen = new Set(),
    dust = []
  if (!capacity || !cut.length) return { found, dust }
  const encode = ([x, y, z]) => x + 256 * y + 65536 * z
  const candidates = cut.flatMap(([x, y, z]) => dirs.map((d) => add([x, y, z], d)))
  let budget = 4800
  for (const start of candidates) {
    if (!capacity || budget <= 0) break
    if (!b.get(...start) || seen.has(encode(start))) continue
    let queue = [start],
      anchored = false
    const visit = new Set([encode(start)])
    for (let i = 0; i < queue.length; i++) {
      if (queue.length > 220 || --budget < 0) {
        anchored = true
        break
      }
      for (const d of dirs) {
        const p = add(queue[i], d),
          k = encode(p)
        if (!b.get(...p) || visit.has(k)) continue
        if (seen.has(k)) {
          anchored = true
          break
        }
        visit.add(k)
        queue.push(p)
      }
      if (anchored) break
    }
    for (const k of visit) seen.add(k)
    if (anchored || queue.length >= 220 || (!b.fixed && queue.length * b.s ** 3 > b.mass * 0.22)) continue
    const pivot = mul(queue.reduce(add, O), 1 / queue.length).map(Math.round)
    const part = new Body('debris', b.world(pivot), b.s, b.q)
    part.name = 'Обломок'
    part.v = add(b.v, rot(b.q, [0.23, 0.52, -0.7]))
    part.w = [0.41, 0.2, -0.18]
    for (const p of queue) part.set(...sub(p, pivot), b.get(...p))
    cut.unshift(
      ...patch(
        b,
        queue.map((p) => [...p, 0]),
      ),
    )
    if (queue.length < 4) dust.push(part.p)
    else {
      found.push(part)
      capacity--
    }
  }
  return { found, dust }
}
