import {
  X,
  Y,
  Z,
  F,
  O,
  I,
  add,
  sub,
  mul,
  unit,
  len,
  dot,
  cross,
  rot,
  inv,
  axis,
  align,
  quat,
  clamp,
} from '../world/math.js'
import { contact, cast, base } from '../world/grid.js'
export const dt = 1 / 90
export function field(bodies, p) {
  let g = 0,
    up = Y,
    body,
    air = 0
  for (const b of bodies) {
    if (b.flat) return { g: b.flat, up: Y, body: b, air: 1 }
    if (!b.g) continue
    const delta = sub(p, b.p),
      r = len(delta)
    const strength = b.g * clamp(1 - Math.max(0, r - b.radius) / (b.radius * 0.85), 0, 1) ** 2
    if (strength > g) {
      up = unit(delta)
      g = strength
      body = b
      air = b.atmo ? clamp(1 - (r - b.radius) / 48, 0, 1) : 0
    }
  }
  return { up, g, body, air }
}
// Broad phase uses a conservative bound. Narrow phase queries occupied cells on both sides.
const skins = new WeakMap()
export function skin(b) {
  let result = skins.get(b)
  if (result && result.revision === b.revision) return result
  let points = [],
    radius = 0
  for (const [k, c] of b.chunks) {
    const [x, y, z] = base(k)
    for (let i = 0; i < 4096; i++)
      if (c.data[i]) {
        const u = x + (i & 15),
          v = y + ((i >> 4) & 15),
          w = z + (i >> 8)
        if (
          b.get(u - 1, v, w) &&
          b.get(u + 1, v, w) &&
          b.get(u, v - 1, w) &&
          b.get(u, v + 1, w) &&
          b.get(u, v, w - 1) &&
          b.get(u, v, w + 1)
        )
          continue
        const pt = mul([u + 0.5, v + 0.5, w + 0.5], b.s)
        points.push(pt)
        radius = Math.max(radius, len(pt) + b.s * 0.9)
      }
  }
  result = { revision: b.revision, points, radius }
  skins.set(b, result)
  return result
}
function touch(obj, other) {
  if (obj.walk) {
    const up = obj.up || Y
    return (
      contact(other, obj.p, 0.42) ||
      contact(other, add(obj.p, mul(up, 0.48)), 0.39) ||
      contact(other, add(obj.p, mul(up, 0.96)), 0.35)
    )
  }
  const { points, radius } = skin(obj)
  const a = other.local(obj.p)
  for (let j = 0; j < 3; j++)
    if (a[j] + radius / other.s <= other.lo[j] || a[j] - radius / other.s >= other.hi[j]) return
  if (other.fixed && other.s >= 0.5 && !contact(other, obj.p, radius)) return
  let best = null
  for (const pt of points) {
    const r = rot(obj.q, pt),
      h = contact(other, add(obj.p, r), obj.s * 0.51)
    if (h && (!best || h.depth > best.depth)) best = { ...h, r }
  }
  return best
}
export function fits(bodies, obj) {
  return !bodies.some((b) => b !== obj && touch(obj, b))
}
export function integrate(bodies, obj, dt, up, driven = false) {
  const steps = Math.max(1, Math.ceil((len(obj.v) * dt) / (obj.walk ? 0.22 : obj.s * 0.42)))
  if (obj.walk) obj.up = up
  obj.grounded = false
  for (let i = 0; i < steps; i++) {
    const prev = obj.p
    obj.p = add(obj.p, mul(obj.v, dt / steps))
    if (len(obj.w) > 0.001) obj.q = quat(axis(obj.w, (len(obj.w) * dt) / steps), obj.q)
    for (const other of bodies) {
      if (other === obj) continue
      const h = touch(obj, other)
      if (!h) continue
      let { n, depth, r } = h
      if ((obj.walk || obj.kind === 'walker') && dot(n, up) < 0.5 && obj.onFloor) {
        const target = obj.p
        obj.p = add(target, mul(up, 1.04))
        if (fits(bodies, obj)) continue
        obj.p = target
      }
      obj.p = add(obj.p, mul(n, depth + 0.0002))
      if (dot(n, up) > 0.45) obj.grounded = true
      const v2 = add(other.v, cross(other.w, sub(obj.p, other.p)))
      const speed = dot(sub(obj.v, v2), n)
      if (speed < 0) {
        const movable = !other.fixed && !other.frozen
        const ratio = movable ? other.mass / (other.mass + obj.mass) : 1
        const j = -speed * (driven ? 1 : 1.28) * ratio
        obj.v = add(obj.v, mul(n, j))
        if (movable) {
          other.sleep = false
          other.quiet = 0
          other.v = sub(other.v, mul(n, (j * obj.mass) / other.mass))
        }
        if (!driven && r) obj.w = add(mul(obj.w, 0.86), mul(cross(r, n), j * 0.25))
      }
      if (!driven) {
        obj.v = mul(obj.v, 0.955)
        obj.w = mul(obj.w, 0.94)
      }
      if (depth > 0.45 && !obj.walk) obj.p = prev
    }
  }
  obj.onFloor = obj.grounded
}
export function movePlayer(actor, bodies, input, f) {
  const { up, g } = f
  let q = actor.q
  if (actor.walk || input.level) {
    const horiz = unit(sub(rot(q, X), mul(up, dot(rot(q, X), up))))
    q = quat(align(rot(q, X), horiz, 0.1), q)
    if (input.level && !actor.walk) q = quat(align(rot(q, Y), up, 0.055), q)
    if (actor.walk && actor.lastUp) q = quat(align(actor.lastUp, up), q)
  }
  actor.lastUp = up
  if (!actor.walk && input.roll) q = quat(q, axis(F, dt * input.roll * 2.35))
  actor.q = q
  const front = rot(q, F),
    side = rot(q, X)
  if (actor.walk) {
    const flat = unit(sub(front, mul(up, dot(front, up))))
    const goal = mul(
      unit(add(mul(flat, input.z), mul(unit(cross(flat, up)), input.x))),
      input.boost ? 8 : 4.7,
    )
    let y = dot(actor.v, up) - g * dt
    if (actor.onFloor && input.y > 0) y = 5.9
    actor.v = add(mul(up, y), add(mul(sub(actor.v, mul(up, dot(actor.v, up))), 0.79), mul(goal, 0.21)))
  } else {
    const thrust = rot(q, unit([input.x, input.y, -input.z]))
    actor.v = add(actor.v, mul(thrust, dt * (input.boost ? 31 : 12)))
    actor.v = sub(actor.v, mul(up, g * 0.16 * dt))
    if (input.brake) actor.v = mul(actor.v, Math.exp(-input.brake * dt))
    const max = input.boost ? 24 : 11
    if (len(actor.v) > max && len(thrust) > 0 && dot(actor.v, thrust) > 0)
      actor.v = mul(unit(actor.v), Math.max(max, len(actor.v) - dt * 18))
  }
  integrate(bodies, actor, dt, up, true)
}
