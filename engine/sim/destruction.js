import { summary, NODE_LIMIT } from '../world/detail.js'
import { Body, patch, valid, palette, key } from '../world/grid.js'
import { ATLAS_LIMIT, BODY_LIMIT, room } from '../world/space.js'
import { add, sub, mul, len, rot, inv, dot, clamp, unit, O } from '../world/math.js'
import { fracture } from './fracture.js'
import { pushAt } from './physics.js'
// All edits are in integer local coordinates, accepted as one transaction.
export function brush(hit, size, shape, material, paint = false) {
  const center = material && !paint ? add(hit.cell, mul(hit.n, size + 1)) : hit.cell
  const edits = []
  for (let i = -size; i <= size; i++)
    for (let j = -size; j <= size; j++)
      for (let k = -size; k <= size; k++) {
        if (shape === 'sphere' && i * i + j * j + k * k > (size + 0.25) ** 2) continue
        const p = add(center, [i, j, k])
        if (!valid(...p)) continue
        const occupied = hit.b.get(...p)
        if (paint ? !occupied : material && occupied) continue
        if (occupied !== material) edits.push([...p, material])
      }
  return edits
}
export function carve(b, p, radius, d = O, behind = 0, ahead = 0, hardness = false) {
  const c = b.local(p),
    v = rot(inv(b.q), d)
  const edits = [],
    end = add(c, mul(v, ahead / b.s)),
    start = sub(c, mul(v, behind / b.s))
  const low = start.map((x, i) => Math.max(b.lo[i], Math.floor(Math.min(x, end[i]) - radius / b.s)))
  const high = start.map((x, i) => Math.min(b.hi[i], Math.ceil(Math.max(x, end[i]) + radius / b.s)))
  for (let x = low[0]; x < high[0]; x++)
    for (let y = low[1]; y < high[1]; y++)
      for (let z = low[2]; z < high[2]; z++) {
        const m = b.get(x, y, z)
        if (!m) continue
        const off = mul(sub([x + 0.5, y + 0.5, z + 0.5], c), b.s)
        const reach = hardness ? radius / Math.sqrt(0.55 + 0.35 * palette[m][2]) : radius
        if (len(sub(off, mul(v, clamp(dot(off, v), -behind, ahead)))) < reach) edits.push([x, y, z, 0])
      }
  return edits
}
export function changeSet(bodies, updates, impulseCenter = null) {
  const free = ATLAS_LIMIT - bodies.reduce((n, b) => n + b.chunks.size, 0)
  let extra = 0,
    nodes = bodies.reduce((n, b) => n + b.nodes, 0)
  for (const [b, edits] of updates) {
    const added = new Set()
    for (const [x, y, z, m] of edits) {
      if (m && !b.chunks.has(key(x, y, z))) added.add(key(x, y, z))
      if (b.nodes || Array.isArray(m)) nodes += summary(m, palette).n - summary(b.tree(x, y, z), palette).n
    }
    extra += added.size
  }
  if (nodes > NODE_LIMIT) throw Error('Лимит детализации')
  if (extra > free) throw Error('Атлас заполнен')
  const back = [],
    dust = [],
    pieces = []
  for (const [b, edits] of updates) {
    if (b.kind === 'gate' || b.projectile || !edits.length) continue
    const undo = patch(b, edits)
    if (!undo.length) continue
    if (!b.mob && edits.some((p) => !p[3])) {
      const cap = Math.min(BODY_LIMIT - bodies.length, 24 - bodies.filter((b) => b.kind === 'debris').length)
      const result = fracture(b, undo, cap)
      dust.push(...result.dust)
      for (const part of result.found) {
        if (room(bodies, part.chunks.size)) {
          bodies.push(part)
          pieces.push(part)
          if (impulseCenter) pushAt(part, part.p, mul(unit(sub(part.p, impulseCenter)), part.mass * 5))
        } else dust.push(part.p)
      }
    }
    const gone = !b.chunks.size && !b.fixed
    if (gone) bodies.splice(bodies.indexOf(b), 1)
    back.push({ b, undo, gone })
  }
  for (const b of bodies)
    if (b.sleep) {
      b.sleep = false
      b.quiet = 0
    }
  return {
    changed: back.length > 0,
    dust,
    pieces,
    undo() {
      for (const part of pieces) {
        const i = bodies.indexOf(part)
        if (i >= 0) bodies.splice(i, 1)
      }
      for (const { b, undo, gone } of back.reverse()) {
        if (gone) bodies.push(b)
        patch(b, undo)
      }
    },
  }
}
