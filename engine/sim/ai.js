import {
  X,
  Y,
  F,
  O,
  add,
  sub,
  mul,
  unit,
  len,
  dot,
  cross,
  rot,
  align,
  quat,
  axis,
  clamp,
} from '../world/math.js'
import { ray } from '../world/grid.js'
import { dt, field, integrate } from './physics.js'
function steer(b, goal, up, bodies, air) {
  const d = unit(goal),
    side = unit(cross(d, up))
  const options = [d]
  for (const angle of [0.72, -0.72, 1.4, -1.4]) options.push(rot(axis(up, angle), d))
  if (air) options.push(unit(add(d, up)), unit(sub(d, up)), up, mul(up, -1))
  let best = d,
    value = -10
  for (const v of options) {
    let clear = 4
    const right = unit(cross(v, up))
    for (const offset of [
      O,
      mul(right, 1.05),
      mul(right, -1.05),
      mul(up, 0.54),
      mul(up, air ? -0.54 : -0.28),
    ]) {
      const h = ray(bodies, add(b.p, offset), v, clear, b)
      if (h) clear = h.t
    }
    let score = dot(v, d) + Math.min(3, clear) * 0.95
    if (score > value) {
      best = v
      value = score
    }
    if (clear >= 3 && v === d) break
  }
  return best
}
export function brain(game, b) {
  const { bodies, actor, time } = game,
    { up, g } = field(bodies, b.p)
  const diff = sub(actor.p, b.p),
    dist = len(diff),
    dir = unit(diff),
    air = b.kind === 'drone'
  if (dist > 100) return
  const facing = air ? dir : unit(sub(dir, mul(up, dot(dir, up))))
  const a = align(F, facing)
  b.q = air ? a : quat(align(rot(a, Y), up), a)
  if (!b.nextPlan || time > b.nextPlan) {
    let goal = facing
    if (air) {
      const strafe = unit(cross(facing, up))
      goal = add(
        mul(dir, clamp((dist - 8) / 4, -1, 1)),
        add(mul(strafe, 0.52 * Math.sin(time * 1.7)), mul(up, 0.49 * Math.cos(time * 1.25))),
      )
    }
    b.plan = steer(b, goal, up, bodies, air)
    b.nextPlan = time + 0.15
  }
  const vel = mul(b.plan, air ? 4.7 : 3.3)
  if (air) b.v = add(mul(b.v, 0.95), mul(vel, 0.05))
  else b.v = add(add(mul(b.v, 0.84), mul(vel, 0.16)), mul(up, dot(b.v, up) * 0.16 - g * dt))
  integrate(bodies, b, dt, up, true)
  b.cool = (b.cool || 0) - dt
  if (b.charge > 0) {
    b.charge -= dt
    b.flash = 0.5 + 0.4 * Math.sin(time * 36)
    if (b.charge <= 0) {
      b.flash = 0
      b.cool = air ? 1.12 : 0.7
      const aim = unit(sub(b.aim, b.p))
      const t = dot(diff, aim),
        miss = len(sub(diff, mul(aim, t)))
      const block = ray(bodies, b.p, aim, t, b)
      game.beam(b.p, block?.point || b.aim, '#ff315b')
      if (!block && t > 0 && miss < (actor.walk ? 0.74 : 1.55) && dist < (air ? 32 : 3.1))
        game.damage(air ? 26 : 34)
    }
  } else if (b.cool <= 0 && dist < (air ? 28 : 2.6) && !ray(bodies, b.p, dir, dist - 0.1, b)) {
    b.charge = air ? 0.63 : 0.31
    b.aim = actor.p
    game.event('warn')
  }
}
