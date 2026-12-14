import { Body } from '../world/grid.js'
import { pathRay, room } from '../world/space.js'
import { add, sub, mul, rot, unit, len, quat, O } from '../world/math.js'
import { dt, pushAt } from './physics.js'
import { carve } from './destruction.js'
// Two fictional tools with different space/time behaviour. Orbs are voxel
// bodies; their centre follows a swept ray rather than sampling end points.
export function launch(game) {
  if (!room(game.bodies, 8) || game.bodies.filter((b) => b.projectile).length >= 8) return
  const b = new Body('nova', game.cam.p, 0.095, game.cam.q)
  b.name = 'Нова'
  b.projectile = true
  b.life = 4
  for (let x = -2; x < 2; x++)
    for (let y = -2; y < 2; y++)
      for (let z = -2; z < 2; z++) {
        const r = Math.hypot(x + 0.5, y + 0.5, z + 0.5)
        if (r < 2) b.set(x, y, z, r < 1 ? 18 : 16)
      }
  b.v = mul(game.front, 33)
  game.bodies.push(b)
  game.cool = 0.66
  game.event('nova')
  return b
}
export function pulseCut(game, p, d) {
  const path = pathRay(game.bodies, p, d, 155),
    h = path.hit
  game.cool = 0.33
  game.event('slice')
  const a = path.segments[0]
  game.beam(add(add(a.p, mul(d, 0.65)), rot(game.actor.q, [-0.3, -0.17, 0])), a.end, '#ffe567')
  if (!h || h.b.kind === 'gate' || h.b.projectile) return
  game.dust(h.point, '#ffec70')
  if (h.b.mob) return game.hurtMob(h.b, 42)
  const edits = carve(h.b, h.point, Math.max(0.63, h.b.s * 1.08), h.d, 0.2, 2.1, true)
  game.applyEdits([[h.b, edits]], h.point)
  pushAt(h.b, h.point, mul(h.d, 8))
}
export function detonate(game, p) {
  const edits = []
  for (const b of [...game.bodies]) {
    if (b.kind === 'gate' || b.projectile) continue
    const distance = len(sub(b.p, p))
    if (!b.fixed && distance < 8) {
      pushAt(b, add(b.p, [0, 0.2, 0]), mul(unit(sub(b.p, p)), (8 - distance) * Math.min(b.mass, 10) * 1.6))
      if (b.mob) game.hurtMob(b, Math.ceil((8 - distance) * 21))
    }
    if (!b.mob) {
      const cut = carve(b, p, 3.8, O, 0, 0, true)
      if (cut.length) edits.push([b, cut])
    }
  }
  if (edits.length) game.applyEdits(edits, p)
  game.dust(p, '#ff337c')
  game.dust(p, '#ffdf8a')
  game.event('boom')
  const distance = len(sub(game.actor.p, p))
  if (distance < 5) game.damage(Math.round(12 * (5 - distance)))
}
export function advanceShots(game) {
  for (const orb of game.bodies.filter((b) => b.projectile)) {
    const path = pathRay(game.bodies, orb.p, unit(orb.v), dt * len(orb.v), orb)
    orb.p = path.end
    orb.v = mul(path.d, len(orb.v))
    orb.q = quat(path.turn, orb.q)
    orb.life -= dt
    if (path.hit || orb.life <= 0) {
      game.remove(orb)
      if (path.hit) detonate(game, path.end)
    }
  }
}
