import { X, Y, Z, O, add, sub, mul, rot, inv, quat, axis, dot, len } from './math.js'
import { ray } from './grid.js'
export const BODY_LIMIT = 128,
  ATLAS_LIMIT = 4096,
  HOPS = 3
export function room(bodies, extra = 1) {
  return bodies.length < BODY_LIMIT && bodies.reduce((n, b) => n + b.chunks.size, 0) + extra <= ATLAS_LIMIT
}
export function linked(bodies) {
  const rings = bodies.filter((b) => b.kind === 'gate' && b.chunks.size)
  return rings.length === 2 ? rings : []
}
// World-space isometry, including roll. Only equal-size apertures are supported.
export function mapping(src, dst) {
  const q = quat(dst.q, quat(axis(Y, Math.PI), inv(src.q)))
  return { q, point: (p) => add(dst.p, rot(q, sub(p, src.p))), direction: (d) => rot(q, d) }
}
export function crossing(gates, p, d, limit) {
  let hit = null
  for (let i = 0; i < gates.length; i++) {
    const src = gates[i],
      n = rot(src.q, Z),
      speed = dot(n, d)
    if (Math.abs(speed) < 1e-10) continue
    const t = dot(n, sub(src.p, p)) / speed
    if (t <= 1e-7 || t > limit) continue
    const point = add(p, mul(d, t))
    if (len(sub(point, src.p)) > 8.6 * src.s) continue
    limit = t
    const dst = gates[1 - i]
    hit = { t, point, n, src, dst, map: mapping(src, dst) }
  }
  return hit
}
// One optical path for editing, line-of-fire, projectiles and the grab tool.
export function pathRay(bodies, p, d, limit = 120, skip) {
  const gates = linked(bodies),
    segments = []
  let travelled = 0,
    turn = [0, 0, 0, 1]
  for (let i = 0; i <= HOPS; i++) {
    const gate = i < HOPS ? crossing(gates, p, d, limit) : null
    const hit = ray(bodies, p, d, gate?.t ?? limit, skip)
    const t = hit?.t ?? gate?.t ?? limit
    const end = add(p, mul(d, t))
    segments.push({ p, end })
    travelled += t
    if (hit || !gate)
      return { hit: hit && { ...hit, t: travelled, d, turn, segments }, segments, end, d, turn }
    limit -= t
    turn = quat(gate.map.q, turn)
    d = gate.map.direction(d)
    p = gate.map.point(end)
  }
}
