import { Body } from '../world/grid.js'
import { axis, X, unit, noise, O } from '../world/math.js'
function planet(seed) {
  const b = new Body('planet')
  const phase = seed === 42017 ? 0 : noise(4, 5, 13, seed) * Math.PI * 2
  Object.assign(b, { fixed: true, radius: 80, g: 10, name: 'Кальдера', atmo: 1 })
  for (let x = -88; x < 88; x++)
    for (let z = -88; z < 88; z++) {
      const u = x + 0.5,
        v = z + 0.5
      const waves =
        3 * Math.sin(u * 0.19 + v * 0.08 + phase) +
        2 * Math.cos(v * 0.31 - u * 0.11 - phase) +
        1.5 * Math.sin(u * 0.52 + v * 0.24)
      const ravine = Math.max(0, 1 - Math.abs(u + 14 + Math.sin(v * 0.2 + phase) * 3) / 5)
      const mesa = Math.max(0, 1 - Math.hypot(u - 14, v + 22) / 17)
      const ridge = Math.max(0, 1 - Math.hypot(u + 31, v + 22) / 15)
      const r = 79 + waves * 0.62
      const r2 = r * r - u * u - v * v
      if (r2 < 0) continue
      const bottom = Math.floor(-Math.sqrt(r2))
      const top = Math.round(-bottom - 18 * ravine + mesa * 25 + ridge * 22)
      for (let y = bottom; y < top; y++) {
        let f = noise(x, y, z, seed),
          h = top - y
        let band = Math.sin(0.8 * y + 0.7 * Math.sin(u * 0.32) + v * 0.06)
        let m =
          h <= 2
            ? f < 0.19
              ? 3
              : 4
            : h < 14
              ? band > 0.45
                ? 3
                : band < -0.45
                  ? 5
                  : 20
              : f < 0.05
                ? 14
                : band > 0.5
                  ? 2
                  : 1
        b.set(x, y, z, m)
      }
    }
  // Pad and runway, inset landing lights, chevrons, pylons.
  b.box(-10, 74, -9, 10, 80, 17, 6)
  b.box(-10, 80, -9, 10, 87, 17, 0)
  for (let x = -10; x < 10; x++)
    for (let z = -9; z < 17; z++) {
      const u = Math.abs(x + 0.5),
        v = Math.abs(z - 6)
      let m = (x + 10) % 5 === 0 || (z + 10) % 6 === 0 ? 8 : 6
      if (u === 8.5) m = z % 4 ? 7 : 10
      if (u === 9.5) m = z & 2 ? 8 : 9
      if ((u === 6.5 && v < 6) || (v === 6 && u < 7)) m = 7
      if (u < 4 && (z === Math.floor(u) - 5 || z === Math.floor(u) - 4)) m = 9
      if ((v < 3 && u === 2.5) || (v === 0 && u < 3)) m = 7
      b.set(x, 79, z, m)
    }
  for (const i of [-10, 9])
    for (const k of [-8, 14]) {
      b.box(i, 80, k, i + 1, 83, k + 1, 8)
      b.set(i, 81, k, 9)
      b.set(i, 83, k, 10)
    }
  // Industrial outcrop with a 90 degree bend and alternating restrictions.
  b.box(8, 75, -31, 22, 89, -14, 2)
  b.box(10, 78, -30, 19, 86, -7, 0)
  b.box(14, 78, -29, 41, 86, -21, 0)
  for (let z = -28; z <= -13; z += 5) {
    b.box(9, 77, z, 20, 87, z + 1, 8)
    b.box(10, 78, z, 19, 86, z + 1, 0)
    for (let x of [9, 19]) {
      b.box(x, 78, z, x + 1, 85, z + 1, 9)
      b.box(x, 80, z + 1, x + 1, 84, z + 2, 10)
    }
    b.box(12, 86, z, 17, 87, z + 1, 18)
  }
  b.box(10, 78, -19, 13, 86, -18, 6)
  b.box(16, 78, -19, 19, 86, -18, 6)
  b.box(22, 78, -29, 23, 80, -21, 6)
  b.box(22, 83, -29, 23, 86, -21, 6)
  b.box(10, 87, -14, 19, 89, -13, 7)
  for (let x = 10; x < 19; x += 2) b.set(x, 87, -13, 9)
  for (const x of [10, 17]) {
    b.box(x, 89, -20, x + 2, 97, -18, 8)
    b.box(x, 93, -20, x + 2, 95, -18, 9)
    b.box(x, 97, -20, x + 2, 98, -18, 11)
  }
  for (let z = -25; z < 0; z++)
    for (let x = 13; x < 16; x++) b.set(x, 77, z, x === 14 && z % 3 === 0 ? 10 : 8)
  // Crane on the opposite lip.
  b.box(-24, 73, -15, -21, 98, -12, 8)
  for (let y = 80; y < 98; y += 4) b.box(-24, y, -15, -21, y + 2, -12, 9)
  b.box(-27, 96, -15, -10, 98, -13, 9)
  b.box(-12, 89, -14, -11, 96, -13, 8)
  b.set(-12, 88, -14, 17)
  b.box(-25, 93, -13, -20, 96, -10, 6)
  b.box(-24, 94, -10, -21, 95, -9, 10)
  return b
}
function moon(seed) {
  const craters = []
  if (seed !== 42017)
    for (let i = 0; i < 15; i++) {
      const a = noise(i, 1, 1, seed) * Math.PI * 2,
        y = noise(i, 2, 2, seed) * 80 - 40,
        r = Math.sqrt(44 ** 2 - y ** 2)
      craters.push([r * Math.cos(a), y, r * Math.sin(a), noise(i, 3, 3, seed) * 6 + 3])
    }
  const b = new Body('moon', [4, 218, -412], 1.5)
  Object.assign(b, { fixed: true, radius: 66, g: 2.4, name: 'Луна' })
  for (let x = -44; x < 44; x++)
    for (let y = -44; y < 44; y++)
      for (let z = -44; z < 44; z++) {
        const u = x + 0.5,
          v = y + 0.5,
          w = z + 0.5,
          r = Math.sqrt(u * u + v * v + w * w)
        if (r > 44) continue
        if (r > 34 && craters.some(([x, y, z, r]) => (u - x) ** 2 + (v - y) ** 2 + (w - z) ** 2 < r * r))
          continue
        const basin = Math.hypot(u + 12, v - 8, w - 44)
        if (basin < 16 || Math.hypot(u - 21, v - 14, w - 33) < 7 || Math.hypot(u + 3, v + 29, w - 35) < 10)
          continue
        const f = noise(x, y, z, seed)
        const grey =
          Math.sin(u * 0.23 + v * 0.32) + Math.cos(w * 0.43 + u * 0.16) + Math.sin(v * 0.45 + w * 0.17)
        b.set(x, y, z, basin < 18 ? 13 : r < 39 ? (f < 0.14 ? 14 : 1) : grey + f * 0.79 < -0.18 ? 13 : 12)
      }
  b.box(3, -6, 16, 5, 6, 45, 0)
  b.box(3, -4, 14, 46, 4, 20, 0)
  for (let z = 20; z <= 42; z += 4) for (let y of [-5, 4]) b.set(2, y, z, 10)
  for (let x = 7; x < 44; x += 4) b.set(x, 4, 17, 17)
  return b
}
function rock(p, r, seed, i) {
  const b = new Body('rock', p, 0.8)
  Object.assign(b, {
    fixed: true,
    name: ['Ядро', 'Вертекс', 'Осколок', 'Риф', 'Кварц', 'Фобос'][i],
    radius: r * 0.8,
    g: 0.26,
    w: i === 1 ? [0.03, 0.095, 0] : O,
  })
  for (let x = -r; x <= r; x++)
    for (let y = -r; y <= r; y++)
      for (let z = -r; z <= r; z++) {
        let h = noise(x, y, z, seed)
        let f = Math.sin(x * 0.55 + y * 0.43) + Math.sin(y * 0.6 - z * 0.33) + Math.cos(x * 0.35 - z * 0.58)
        if (Math.hypot(x * 0.93 + z * 0.2, y * 1.14, z) < r * 0.86 + f * 0.83 + h)
          b.set(x, y, z, f < -1.35 ? (h > 0.87 ? 10 : 19) : f > 0.98 ? 13 : h > 0.69 ? 2 : 1)
      }
  return b
}
export function orbit(seed = 42017) {
  const bodies = [
    planet(seed),
    moon(seed),
    ...[
      [[190, 216, -284], 18],
      [[-104, 148, -177], 19],
      [[-64, 157, -206], 9],
      [[239, 197, -261], 13],
      [[-101, 161, -216], 11],
      [[151, 174, -307], 11],
    ].map(([p, r], i) => {
      if (seed !== 42017 && i > 0) {
        p = p.map((v, j) => v + (noise(i, j, 93, seed) - 0.5) * 34)
        r += Math.floor(noise(i, 0, 151, seed) * 8) - 4
      }
      return rock(p, r, seed, i)
    }),
  ]
  bodies.forEach((b, i) => (b.baseId = i))
  return {
    seed,
    bodies,
    start: [0.25, 82.1, 11],
    q: axis(X, 0.045),
    fov: 69,
    sun: unit([-0.72, 0.74, 0.36]),
    sky: [1, 0.64, 0.43],
    air: 0.84,
    nav: [0, 1, 2, 3],
  }
}
