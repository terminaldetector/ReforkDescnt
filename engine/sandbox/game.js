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
  rot,
  inv,
  unit,
  axis,
  align,
  quat,
  len,
  dot,
  cross,
  clamp,
} from '../world/math.js'
import { Body, patch, ray, cast, contact, palette, valid } from '../world/grid.js'
import { movePlayer, dt, field, integrate, fits, skin } from '../sim/physics.js'
import { brain } from '../sim/ai.js'
import { fracture } from '../sim/fracture.js'
import { model, names } from './models.js'
export const toolsList = ['Импульс', 'Бур', 'Блок', 'Захват']
export const idle = { x: 0, y: 0, z: 0, roll: 0, boost: false, brake: 0 }
export class Game {
  constructor(world, event = () => {}) {
    Object.assign(this, {
      world,
      bodies: world.bodies,
      event,
      ai: true,
      god: false,
      time: 0,
      dead: 0,
      history: [],
      effects: [],
      cool: 0,
      tool: 0,
      material: 9,
      hold: 5,
      hit: 0,
      notice: '',
      until: 0,
      deaths: 0,
    })
    this.respawn()
  }
  respawn() {
    this.actor = model('glider', this.world.start, this.world.q)
    this.hp = 100
    this.held = null
    this.dead = 0
    this.hit = 0
    for (let i = 0; i < 32 && !fits(this.bodies, this.actor); i++) this.actor.p = add(this.actor.p, Y)
  }
  get cam() {
    let a = this.actor
    return { p: a.walk ? add(a.p, mul(field(this.bodies, a.p).up, 0.96)) : a.p, q: a.q, fov: this.world.fov }
  }
  get front() {
    return rot(this.actor.q, F)
  }
  get env() {
    const f = field(this.bodies, this.actor.p)
    return { ...f, air: f.air * this.world.air, sky: this.world.sky, sun: this.world.sun }
  }
  look(x, y) {
    const a = this.actor,
      up = a.walk ? this.env.up : rot(a.q, Y)
    a.q = quat(axis(up, -x), a.q)
    const q = quat(a.q, axis(X, -y))
    if (!a.walk || Math.abs(dot(rot(q, F), up)) < 0.998) a.q = q
  }
  message(s) {
    this.notice = s
    this.until = this.time + 2.25
  }
  target(limit = 55) {
    return ray(this.bodies, this.cam.p, this.front, limit)
  }
  remove(b) {
    const i = this.bodies.indexOf(b)
    if (i >= 0) this.bodies.splice(i, 1)
    if (this.held === b) this.held = null
  }
  remember(fn) {
    this.history.push(fn)
    if (this.history.length > 36) this.history.shift()
    this.event('change')
  }
  undo() {
    if (!this.history.length) return this.message('Нет правок')
    this.history.pop()()
    this.event('change')
    this.message('Действие отменено')
  }
  damage(amount) {
    if (this.god || this.dead) return
    this.hp = Math.max(0, this.hp - amount)
    this.hit = 0.55
    this.event('damage')
    if (!this.hp) {
      this.dead = 2.1
      this.held = null
      this.deaths++
      this.event('death')
    }
  }
  beam(p, end, color) {
    this.effects.push({ p, end, color, life: 0.17 })
  }
  dust(p, color = '#ffbc78') {
    for (let i = 0; i < 12; i++)
      this.effects.push({
        p,
        color,
        v: mul(unit([Math.random() - 0.5, Math.random() - 0.5, Math.random() - 0.5]), Math.random() * 4),
        life: 0.36,
      })
  }
  select(n) {
    this.tool = n
    this.held = null
    this.cool = 0
  }
  action(alt = false) {
    if (this.dead || this.cool > 0) return
    const p = this.cam.p,
      d = this.front,
      h = this.target(this.tool === 0 ? 130 : 38)
    if (this.tool === 3) {
      this.cool = 0.18
      if (this.held) {
        if (alt) this.held.v = mul(d, 14)
        this.held = null
        return
      }
      if (!h || h.b.fixed) return this.message('Наведите на объект')
      this.held = h.b
      this.held.frozen = false
      this.held.sleep = false
      this.hold = clamp(len(sub(h.b.p, p)), 3, 15)
      return
    }
    if (this.tool === 0) {
      this.cool = 0.205
      this.event('shot')
      const muzzle = add(add(p, mul(d, 0.95)), rot(this.actor.q, [0.34, -0.23, 0]))
      this.beam(muzzle, h?.point || add(p, mul(d, 100)), '#7dfcff')
      if (h) {
        this.dust(h.point, '#86fff3')
        if (h.b.mob) {
          h.b.hp -= 28
          h.b.flash = 1
          if (h.b.hp <= 0) {
            this.remove(h.b)
            this.event('change')
            this.message('Цель уничтожена')
          }
        } else if (!h.b.fixed && !h.b.frozen) {
          h.b.sleep = false
          h.b.v = add(h.b.v, mul(d, 12 / Math.max(0.5, h.b.mass)))
        }
      }
      return
    }
    if (!h) return
    const { b, cell, n, m } = h
    const edits = []
    if (this.tool === 1) {
      const radius = 2.75
      let c = b.local(h.point),
        r = (radius + 4.1) / b.s,
        dir = rot(inv(b.q), d)
      for (let x = Math.floor(c[0] - r); x < c[0] + r; x++)
        for (let y = Math.floor(c[1] - r); y < c[1] + r; y++)
          for (let z = Math.floor(c[2] - r); z < c[2] + r; z++) {
            const off = mul(sub([x + 0.5, y + 0.5, z + 0.5], c), b.s)
            if (b.get(x, y, z) && len(sub(off, mul(dir, clamp(dot(off, dir), -1.6, 4.1)))) < radius)
              edits.push([x, y, z, 0])
          }
      this.cool = 0.085 * palette[m][2]
      this.dust(h.point)
      this.event('drill')
    } else {
      this.cool = 0.185
      const dest = alt ? add(cell, n) : cell
      if (!valid(...dest)) return this.message('Граница сетки')
      if (alt && len(sub(b.world(add(dest, [0.5, 0.5, 0.5])), this.actor.p)) < 1.6)
        return this.message('Слишком близко')
      edits.push([...dest, alt ? this.material : 0])
      this.event('block')
    }
    const undo = patch(b, edits)
    const capacity = Math.min(
      40 - this.bodies.length,
      8 - this.bodies.filter((x) => x.kind === 'debris').length,
    )
    const { found, dust } = alt || b.mob ? { found: [], dust: [] } : fracture(b, undo, capacity)
    this.bodies.push(...found)
    for (const p of dust) this.dust(p)
    for (const a of this.bodies)
      if (a.sleep) {
        a.sleep = false
        a.quiet = 0
      }
    const gone = !b.chunks.size && !b.fixed
    if (gone) this.remove(b)
    this.remember(() => {
      for (const a of found) this.remove(a)
      if (gone && this.bodies.length < 40) this.bodies.push(b)
      patch(b, undo)
    })
  }
  spawn(kind) {
    if (this.dead) return
    if (this.bodies.length >= 40) return this.message('Лимит тел • 40')
    const d = this.front,
      cam = this.cam
    const dist = kind === 'drone' ? 8 : kind === 'gate' ? 7 : 6
    const h = this.target(dist + 1)
    let p = h ? add(h.point, mul(h.normal, kind === 'gate' ? 3 : 1.55)) : add(cam.p, mul(d, dist))
    let f = field(this.bodies, p)
    if (kind === 'walker') {
      const floor = ray(this.bodies, p, mul(f.up, -1), 35)
      if (floor) p = add(floor.point, mul(f.up, 1.08))
    }
    const b = model(kind, p, kind === 'gate' || kind === 'glider' ? cam.q : align(Y, f.up))
    for (let i = 0; i < 8 && !fits(this.bodies, b); i++) b.p = add(b.p, mul(f.up, 0.6))
    if (!fits(this.bodies, b) || len(sub(b.p, this.actor.p)) < 2) return this.message('Нет места')
    if (kind === 'gate') {
      const gates = this.bodies.filter((a) => a.kind === 'gate')
      if (gates.length === 2) return this.message('Уже есть пара порталов')
      if (gates.length)
        for (const c of b.chunks.values())
          for (let i = 0; i < c.data.length; i++) if (c.data[i] === 10) c.data[i] = 11
    }
    this.bodies.push(b)
    this.message(
      b.name + (kind === 'gate' ? ' • ' + this.bodies.filter((x) => x.kind === 'gate').length + '/2' : ''),
    )
    this.remember(() => this.remove(b))
    return b
  }
  manipulate(del = false) {
    const b = this.held || this.target(28)?.b
    if (!b || b.fixed) return this.message('Наведите на объект')
    if (del) {
      this.remove(b)
      this.remember(() => {
        if (this.bodies.length < 40) this.bodies.push(b)
      })
      this.message('Объект удалён')
    } else {
      b.frozen = !b.frozen
      this.held = null
      b.v = O
      b.w = O
      this.message(b.frozen ? 'Объект заморожен' : 'Объект свободен')
    }
  }
  board() {
    if (this.dead) return
    const a = this.actor
    if (a.walk) {
      const b = this.bodies.find((b) => b.kind === 'glider' && len(sub(a.p, b.p)) < 5.5)
      if (!b) return this.message('Подойдите к глайдеру')
      b.frozen = false
      b.sleep = false
      this.remove(b)
      this.actor = b
      this.message('Глайдер • 6DoF')
    } else {
      const { up, g } = this.env
      if (g < 0.05 || len(a.v) > 4 || this.bodies.length >= 40)
        return this.message('Для выхода затормозите у поверхности')
      const walk = { walk: true, up, v: O, w: O, q: a.q, mass: 1 }
      let ok = false
      for (const v of [X, mul(X, -1), Z, F]) {
        const p = add(a.p, mul(rot(a.q, v), 2.65))
        const h = ray(this.bodies, p, mul(up, -1), 5)
        if (!h) continue
        walk.p = add(h.point, mul(up, 0.48))
        if (fits([...this.bodies, a], walk)) {
          ok = true
          break
        }
      }
      if (!ok) return this.message('Нет места для выхода')
      walk.q = quat(align(rot(a.q, Y), up), a.q)
      a.v = O
      a.w = O
      a.frozen = true
      this.bodies.push(a)
      this.actor = walk
      this.message('Пешком • F вернуться')
    }
    this.held = null
    this.event('change')
  }
  portals(old) {
    if (this.time < this.lockUntil) return
    const gates = this.bodies.filter((b) => b.kind === 'gate')
    if (gates.length !== 2) return
    for (let i = 0; i < 2; i++) {
      const src = gates[i],
        dst = gates[1 - i],
        a = this.actor
      const p = src.local(a.p),
        prev = src.local(old)
      if (p[2] * prev[2] > 0 || p[2] === prev[2] || Math.hypot(p[0], p[1]) > 8) continue
      const q = quat(dst.q, quat(axis(Y, Math.PI), inv(src.q)))
      a.p = dst.world([-p[0], p[1], -Math.sign(p[2] || 1) * 3])
      a.q = quat(q, a.q)
      a.v = rot(q, a.v)
      this.lockUntil = this.time + 0.6
      this.message('Переход')
      break
    }
  }
  step(control = idle) {
    this.time += dt
    this.cool -= dt
    this.hit = Math.max(0, this.hit - dt)
    this.effects = this.effects.filter((e) => (e.life -= dt) > 0)
    for (const e of this.effects) if (e.v) e.p = add(e.p, mul(e.v, dt))
    if (this.dead) {
      if ((this.dead -= dt) <= 0) {
        this.respawn()
        this.message('Возрождение • ' + this.world.bodies[0].name)
      }
      return
    }
    const old = this.actor.p
    movePlayer(this.actor, this.bodies, control, this.env)
    this.portals(old)
    if (control.fire && this.tool !== 3) this.action(control.alt)
    for (const b of this.bodies) {
      b.flash = Math.max(0, (b.flash || 0) - dt * 4)
      if (b.fixed) {
        if (len(b.w)) b.q = quat(axis(b.w, len(b.w) * dt), b.q)
        continue
      }
      if (b.frozen || b.sleep) continue
      const { up, g } = field(this.bodies, b.p)
      if (b === this.held) {
        const target = add(this.cam.p, mul(this.front, this.hold))
        b.v = mul(sub(target, b.p), 8)
        if (len(b.v) > 18) b.v = mul(unit(b.v), 18)
        b.w = control.turn ? mul(rot(this.actor.q, control.turn), 2) : O
      } else if (b.mob) {
        if (this.ai) brain(this, b)
        continue
      } else b.v = sub(b.v, mul(up, g * dt))
      integrate(this.bodies, b, dt, up)
      if (b !== this.held && len(b.v) + len(b.w) < 0.14) {
        b.quiet = (b.quiet || 0) + dt
        if (b.quiet > 0.72) {
          b.sleep = true
          b.v = O
          b.w = O
        }
      } else b.quiet = 0
    }
  }
}
