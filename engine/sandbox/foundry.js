import { orbit } from './orbit.js'
import { Body } from '../world/grid.js'
import { X, Y, Z, O, I, add, mul, noise, axis, unit } from '../world/math.js'
import { model } from './models.js'
export function randomStream(seed) {
  let x = seed >>> 0
  return () => {
    x = (Math.imul(x, 1664525) + 1013904223) >>> 0
    return x / 4294967296
  }
}
// Ribbed annular shipyard. The trusses, lamps, plates and conduits are editable cells.
function wheel(p, seed) {
  const b = new Body('yard', p, 0.2)
  Object.assign(b, { fixed: true, name: 'Верфь', radius: 22 })
  const rng = randomStream(seed)
  const paint = [9, 19, 17, 5][seed % 4]
  for (let x = -110; x < 110; x++)
    for (let y = -110; y < 110; y++) {
      const u = x + 0.5,
        v = y + 0.5,
        r = Math.hypot(u, v)
      const angle = Math.atan2(v, u) + Math.PI
      const sector = Math.floor((angle * 12) / Math.PI)
      const a = (angle * 12) / Math.PI - sector
      const s = Math.abs(a - 0.5)
      const gap = sector % 3 === 0,
        fin = sector % 2 === 0
      const deep = Math.floor(noise(sector, 1, 7, seed) * 6)
      let depth = 0,
        mat = 6
      if (r >= 32 && r < 40) {
        depth = 10
        mat = r < 33 ? 10 : r < 35 ? 8 : r < 39 ? 7 : paint
      }
      if (r >= 40 && r < 70 && s < 0.14 && fin) {
        depth = 4
        mat = s < 0.065 ? 8 : 7
      }
      if (r >= 70 && r < 84) {
        depth = 6
        mat = r < 73 || r > 80 ? 8 : paint
      }
      if (r >= 84 && r < 104 && s < 0.45 && !gap) {
        depth = 8 + deep
        mat = r < 87 || r > 101 ? 6 : 7
      }
      if (r >= 104 && r < 109 && s < 0.24 && fin) {
        depth = 5
        mat = paint
      }
      if (!depth) continue
      if (s > 0.445 && r < 84) mat = 8
      if (s < 0.17 && r > 92 && r < 96) mat = 8
      if (
        (r > 93 && r < 95 && s < 0.13) ||
        (r > 71 && r < 72 && s < 0.23) ||
        (fin && s < 0.018 && r > 44 && r < 67)
      )
        mat = 10
      if (s < 0.2 && r >= 35 && r < 37) mat = paint
      for (let z = -depth; z <= depth; z++)
        if (Math.abs(z) >= depth - 1 || s > 0.4 || r < 34 || r > 102 || x % 8 === 0 || y % 8 === 0)
          b.set(x, y, z, Math.abs(z) === depth ? mat : 8)
    }
  for (let i = 0; i < 32; i++) {
    const a = (Math.PI * 2 * i) / 32,
      x = Math.round(Math.cos(a) * 76),
      y = Math.round(Math.sin(a) * 76)
    const w = 2 + Math.floor(rng() * 4),
      d = 10 + Math.floor(rng() * 22)
    b.box(x - w, y - w, -d, x + w, y + w, d, 8)
    b.box(x - w, y - w, d - 6, x + w, y + w, d - 2, i % 3 ? 7 : paint)
    b.box(x - 1, y - 1, d, x + 1, y + 1, d + 2, i % 4 ? 18 : 11)
  }
  for (const side of [-1, 1]) {
    const x = side * 33
    for (let z = 8; z < 110; z++) {
      const k = z % 18
      b.box(x - 4, -23, z, x + 4, -14, z + 1, k < 4 ? 8 : k < 8 ? paint : 6)
      b.box(x - 1, -14, z, x + 1, -13, z + 1, k > 4 ? 10 : 8)
      if (k === 0) {
        b.box(x - 3, -26, z, x + 3, 10, z + 3, 8)
        b.box(x - 3, -8, z, x + 3, 5, z + 3, 7)
        b.box(x - 2, 10, z, x + 2, 11, z + 3, 11)
      }
    }
  }
  b.box(-35, -24, -40, 35, -20, 109, 8)
  for (let z = -40; z < 109; z++)
    for (let x = -30; x < 30; x++) {
      const u = Math.abs(x + 0.5)
      b.set(x, -20, z, u > 28 || z % 13 === 0 ? 8 : u > 26 || u < 1 ? 7 : u > 24 ? paint : 6)
      if (u === 16.5) b.set(x, -20, z, z % 5 === 0 ? 10 : 8)
    }
  return b
}
function vault(p, seed) {
  const b = new Body('vault', p, 0.16)
  Object.assign(b, { fixed: true, name: 'Реактор', radius: 19 })
  const rng = randomStream(seed)
  // An open gallery in the X direction and removable pressure bulkheads.
  for (let x = -115; x < 112; x++) {
    const stripe = (x + 120) % 24
    const rib = stripe < 3
    const w = rib ? 24 : 29
    for (let y = -34; y <= 34; y++)
      for (let z = -34; z <= 34; z++) {
        const r = Math.max(Math.abs(y), Math.abs(z), Math.floor((Math.abs(y) + Math.abs(z)) * 0.72))
        if (r < w || r > 32) continue
        let m = rib ? 8 : r > w ? 6 : stripe === 4 ? 8 : 7
        if (rib && r === w) m = Math.abs(y) < 10 || Math.abs(z) < 10 ? 11 : 9
        if (!rib && r === w && Math.abs(z) > 23 && Math.abs(y) < 3) m = stripe < 18 ? 9 : 8
        if (!rib && r === w && Math.abs(y) > 24 && Math.abs(z) === 15) m = 18
        b.set(x, y, z, m)
      }
  }
  for (const x of [20, 85]) {
    b.box(x, -30, -30, x + 3, 31, 31, 6)
    b.box(x, -21, -21, x + 3, 22, 22, 8)
    b.box(x, -18, -18, x + 3, 19, 19, 9)
    b.box(x, -15, -15, x + 2, 16, 16, 7)
    b.box(x, -2, -18, x + 1, 3, 19, 11)
    b.box(x, -18, -2, x + 1, 19, 3, 11)
  }
  for (let i = 0; i < 25; i++) {
    const x = Math.floor(rng() * 190) - 96,
      z = Math.floor(rng() * 40) - 20
    const h = 35 + Math.floor(rng() * 28)
    b.box(x - 3, 31, z - 3, x + 4, h, z + 4, i % 3 === 0 ? 9 : 6)
    b.box(x - 2, h, z - 2, x + 3, h + 1, z + 3, 10)
  }
  return b
}
function outpost(p, seed, side) {
  const rng = randomStream(seed)
  const b = new Body('dock', p, 0.25, axis(Z, side * 0.18))
  Object.assign(b, { fixed: true, name: 'Причал', radius: 23 })
  b.box(-14, -16, -100, 14, 16, 100, 8)
  for (let z = -100; z < 100; z += 20) {
    const w = 16 + Math.floor(rng() * 18),
      h = 19 + Math.floor(rng() * 25)
    b.box(-w, -h, z, w, h, z + 17, 7)
    b.box(-w, -h, z + 4, w, h, z + 9, side < 0 ? 19 : 9)
    b.box(-w + 1, -h + 1, z + 17, w - 1, h - 1, z + 19, 6)
    for (let i = -h + 4; i < h - 3; i += 8) b.box(-w, i, z + 10, w, i + 2, z + 15, rng() < 0.3 ? 10 : 8)
    if (rng() < 0.45) {
      b.box(-3, h, z, 3, h + 30, z + 5, 6)
      b.box(-2, h + 30, z, 2, h + 33, z + 4, 11)
    }
  }
  return b
}
export function foundry(seed = 9301) {
  const world = orbit(seed)
  const center = [0, 178, -149]
  const station = wheel(center, seed),
    bay = vault([78, 178, -149], seed)
  const a = model('gate', add(center, [0, 0, 9]), I),
    b = model('gate', add(bay.p, [-11, 0, 0]), axis(Y, Math.PI / 2))
  a.name = 'Шлюз A'
  b.name = 'Шлюз B'
  for (let i = -11; i < 11; i++)
    for (let j = -11; j < 11; j++) for (let z = -1; z <= 0; z++) if (b.get(i, j, z) === 10) b.set(i, j, z, 11)
  const rand = randomStream(seed)
  const extra = [station, bay, a, b]
  for (let j = 0; j < 4; j++) {
    const side = j % 2 === 0 ? -1 : 1
    extra.push(
      outpost(add(center, [side * (26 + rand() * 22), (rand() - 0.5) * 36, -12 - j * 18]), seed + j, side),
    )
  }
  for (let j = 0; j < 11; j++) {
    const p = add(center, [(rand() - 0.5) * 35, (rand() - 0.5) * 22, -25 - rand() * 45])
    const item = model(j % 2 ? 'crate' : 'beam', p, axis(Y, rand() * 3))
    item.w = [0.08, 0.14, rand() * 0.28]
    extra.push(item)
  }
  for (const obj of extra) {
    obj.baseId = world.bodies.length
    world.bodies.push(obj)
  }
  return {
    ...world,
    site: true,
    start: add(center, [0, 0, 19]),
    q: I,
    fov: 73,
    nav: [0, 1, 2],
    sun: unit([-0.58, 0.65, 0.49]),
  }
}
