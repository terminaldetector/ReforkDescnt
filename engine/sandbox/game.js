import { brushCenter, refineBrush, DETAIL_BITS } from '../world/detail.js'
import { Extensions } from '../sim/extensions.js'
import { gravityModule } from './gravity.js'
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
import { brush, carve, changeSet } from '../sim/destruction.js'
import { pathRay, room, BODY_LIMIT } from '../world/space.js'
import { launch, pulseCut, advanceShots } from '../sim/energy.js'
import { pushAt } from '../sim/physics.js'
import { model, names } from './models.js'
export const toolsList = ['Импульс', 'Бур', 'Кисть', 'Захват', 'Резак', 'Нова']
export const idle = { x: 0, y: 0, z: 0, roll: 0, boost: false, brake: 0 }
export class Game {
  constructor(world, event = () => {}, extensions = new Extensions().register('gravity', gravityModule)) {
    this.extensions = extensions
    world.components ??= {}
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
      size: 0,
      depth: 0,
      zoom: 1,
      shape: 'sphere',
      paint: false,
      hit: 0,
      notice: '',
      until: 0,
      deaths: 0,
    })
    this.respawn()
    this.extensions.emit('ready', this)
  }
  respawn() {
    this.actor = model('glider', this.world.start, this.world.q)
    this.zoom = 1
    this.hp = 100
    this.held = null
    this.dead = 0
    this.hit = 0
    for (let i = 0; i < 32 && !fits(this.bodies, this.actor); i++) this.actor.p = add(this.actor.p, Y)
  }
  get cam() {
    let a = this.actor
    return {
      p: a.walk ? add(a.p, mul(field(this.bodies, a.p).up, 0.96)) : a.p,
      q: a.q,
      fov: (360 / Math.PI) * Math.atan(Math.tan((this.world.fov * Math.PI) / 360) / this.zoom),
    }
  }
  get front() {
    return rot(this.actor.q, F)
  }
  get env() {
    const f = field(this.bodies, this.actor.p)
    return { ...f, air: f.air * this.world.air, sky: this.world.sky, sun: this.world.sun }
  }
  get presentation() {
    const env = this.env
    const h = this.tool === 2 ? this.target(38) : null
    if (h && h.b.kind !== 'gate')
      env.brush = {
        b: h.b,
        cell: this.depth ? brushCenter(h, this.depth) : h.cell,
        scale: 1 << this.depth,
        inspect: this.zoom > 1 ? h.n : null,
        r: this.size,
        square: this.shape === 'box',
      }
    return env
  }
  setDepth(n) {
    this.depth = clamp(Math.round(n), 0, DETAIL_BITS)
    this.select(2)
    if (this.zoom > 1) this.magnify(true)
  }
  magnify(force = false) {
    if (!force && this.zoom > 1) {
      this.zoom = 1
      return
    }
    this.select(2)
    const h = this.target(38)
    if (!h) {
      this.zoom = 1
      return this.message('Наведите на поверхность до 38 м')
    }
    this.zoom = clamp((h.t * (1 << this.depth)) / (h.b.s * 22), 2, 65536)
  }
  look(x, y) {
    x /= this.zoom
    y /= this.zoom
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
    return pathRay(this.bodies, this.cam.p, this.front, limit).hit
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
    if (n !== 2) this.zoom = 1
    this.tool = n
    this.held = null
    this.cool = 0
  }
  hurtMob(b, n) {
    b.hp -= n
    b.flash = 1
    if (b.hp <= 0) {
      this.remove(b)
      this.message('Цель уничтожена')
    }
    this.event('change')
  }
  applyEdits(updates, origin = null) {
    try {
      const change = changeSet(this.bodies, updates, origin)
      for (const p of change.dust.slice(0, 12)) this.dust(p)
      if (this.held && !this.bodies.includes(this.held)) this.held = null
      if (change.changed) {
        this.remember(change.undo)
        this.extensions.emit('edited', this, { updates, change })
      }
      return change
    } catch (e) {
      this.message(e.message)
    }
  }
  action(alt = false) {
    if (this.dead || this.cool > 0) return
    const p = this.cam.p,
      d = this.front
    if (this.extensions.tools.has(String(this.tool)))
      return this.extensions.tools.get(String(this.tool))(this, alt)
    if (this.tool === 4) return pulseCut(this, p, d)
    if (this.tool === 5) return launch(this)
    const path = pathRay(this.bodies, p, d, this.tool === 0 ? 130 : 38),
      h = path.hit
    if (this.tool === 3) {
      this.cool = 0.18
      if (this.held) {
        if (alt) this.held.v = mul(pathRay(this.bodies, p, d, this.hold, this.held).d, 14)
        this.held = null
        return
      }
      if (!h || h.b.fixed || h.b.kind === 'gate' || h.b.projectile) return this.message('Наведите на объект')
      this.held = h.b
      this.held.frozen = false
      this.held.sleep = false
      this.hold = clamp(h.t + 0.65, 3, 15)
      return
    }
    if (this.tool === 0) {
      this.cool = 0.205
      this.event('shot')
      const muzzle = add(add(p, mul(d, 0.95)), rot(this.actor.q, [0.34, -0.23, 0]))
      this.beam(muzzle, path.segments[0].end, '#7dfcff')
      if (h) {
        this.dust(h.point, '#86fff3')
        if (h.b.mob) this.hurtMob(h.b, 28)
        else pushAt(h.b, h.point, mul(h.d, 12))
      }
      return
    }
    if (!h || h.b.projectile || h.b.kind === 'gate') return
    const { b, m } = h
    let edits
    if (this.tool === 1) {
      edits = carve(b, h.point, 2.75, h.d, 1.6, 4.1)
      this.cool = 0.085 * palette[m][2]
      this.dust(h.point)
      this.event('drill')
    } else {
      this.cool = 0.185
      edits = this.depth
        ? refineBrush(h, this.depth, this.size, this.shape, alt ? this.material : 0, alt && this.paint)
        : brush(h, this.size, this.shape, alt ? this.material : 0, alt && this.paint)
      if (
        alt &&
        !this.paint &&
        edits.some(([x, y, z]) => len(sub(b.world([x + 0.5, y + 0.5, z + 0.5]), this.actor.p)) < 1.6)
      )
        return this.message('Слишком близко')
      this.event('block')
    }
    this.applyEdits([[b, edits]])
  }
  insert(b) {
    if (!room(this.bodies, b.chunks.size)) return this.message('Нет места в мире')
    this.bodies.push(b)
    this.remember(() => this.remove(b))
    return b
  }
  spawn(kind) {
    if (this.dead) return
    if (!room(this.bodies, 8)) return this.message('Нет места в мире')
    const d = this.front,
      cam = this.cam
    const dist = kind === 'drone' ? 8 : kind === 'gate' ? 7 : 6
    const h = ray(this.bodies, cam.p, d, dist + 1)
    let p = h ? add(h.point, mul(h.normal, kind === 'gate' ? 3 : 1.55)) : add(cam.p, mul(d, dist))
    let f = field(this.bodies, p)
    if (kind === 'walker') {
      const floor = ray(this.bodies, p, mul(f.up, -1), 35)
      if (floor) p = add(floor.point, mul(f.up, 1.08))
    }
    const custom = this.extensions.models.get(kind)
    const b = custom
      ? custom(p, cam.q)
      : model(kind, p, kind === 'gate' || kind === 'glider' ? cam.q : align(Y, f.up))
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
    if (!b || b.fixed || b.projectile || (!del && b.kind === 'gate'))
      return this.message('Наведите на объект')
    if (del) {
      this.remove(b)
      this.remember(() => {
        if (this.bodies.length < BODY_LIMIT) this.bodies.push(b)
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
      if (g < 0.05 || len(a.v) > 4 || !room(this.bodies, 8))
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
    this.extensions.emit('beforeStep', this, { dt, control })
    const passages = this.actor.transits
    const env = this.env
    if (this.zoom > 1 && !this.actor.walk) {
      if (control.x || control.y || control.z || control.roll) this.zoom = 1
      else {
        env.g = 0
        this.actor.v = O
      }
    }
    movePlayer(this.actor, this.bodies, control, env)
    if (passages !== this.actor.transits) {
      this.message('Переход')
      this.extensions.emit('transit', this, this.actor)
    }
    advanceShots(this)
    if (control.fire && this.tool !== 3) this.action(control.alt)
    for (const b of this.bodies) {
      if (b.projectile) continue
      b.flash = Math.max(0, (b.flash || 0) - dt * 4)
      if (b.fixed) {
        if (len(b.w)) b.q = quat(axis(b.w, len(b.w) * dt), b.q)
        continue
      }
      if (b.frozen || b.sleep) continue
      const { up, g } = field(this.bodies, b.p, b)
      const crossed = b.transits
      if (b === this.held) {
        const path = pathRay(this.bodies, this.cam.p, this.front, this.hold, b)
        let target = path.end
        // Pull through the plane using the virtual continuation on the object's side.
        const virtual = add(this.cam.p, mul(this.front, this.hold))
        if (path.segments.length > 1 && len(sub(b.p, virtual)) < len(sub(b.p, target))) target = virtual
        if (path.segments.length === 1 && len(sub(target, b.p)) > 22) {
          const far = pathRay(this.bodies, this.cam.p, this.front, 25, b)
          if (far.segments.length > 1) {
            const [a, c] = far.segments
            target = add(c.p, mul(rot(far.turn, this.front), this.hold - len(sub(a.end, a.p))))
          }
        }
        if (len(sub(target, b.p)) > 22) {
          this.held = null
          continue
        }
        b.v = mul(sub(target, b.p), 8)
        if (len(b.v) > 18) b.v = mul(unit(b.v), 18)
        b.w = control.turn ? mul(rot(this.actor.q, control.turn), 2) : O
      } else if (b.mob) {
        if (this.ai) brain(this, b)
        if (crossed !== b.transits) this.extensions.emit('transit', this, b)
        continue
      } else b.v = sub(b.v, mul(up, g * dt))
      integrate(this.bodies, b, dt, up)
      if (crossed !== b.transits) this.extensions.emit('transit', this, b)
      if (b !== this.held && len(b.v) + len(b.w) < 0.14) {
        b.quiet = (b.quiet || 0) + dt
        if (b.quiet > 0.72) {
          b.sleep = true
          b.v = O
          b.w = O
        }
      } else b.quiet = 0
    }
    this.extensions.emit('afterStep', this, { dt, control })
  }
}
