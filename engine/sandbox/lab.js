import { Body, patch } from '../world/grid.js'
import { axis, X, unit } from '../world/math.js'
// Rebuilt from measurements in HybridRenderCheck, origin (14,201,14).
export function lab(seed = 701) {
  const b = new Body('stand', [0, 0, 0], 0.25)
  Object.assign(b, { fixed: true, baseId: 0, flat: 8, name: 'Стенд' })
  b.box(-48, -4, -36, 56, 0, 44, 7)
  function block(x, y, z, m) {
    b.box(x * 4, y * 4, z * 4, x * 4 + 4, y * 4 + 4, z * 4 + 4, m)
  }
  for (const c of [-6, 6])
    for (let x = -4; x <= 4; x++)
      for (let z = -4; z <= 4; z++)
        for (let y = 0; y < 5 - Math.max(Math.abs(x), Math.abs(z)); y++) block(c + x, y, z - 1, 1)
  block(6, 2, 4, 1)
  for (let y = 0; y < 4; y++) block(11, y, 0, 5)
  for (const x of [-4, -2]) {
    block(x, 1, 5, x === -4 ? 17 : 5)
    for (let i = 0; i < 4; i++)
      for (let j = 0; j < 4; j++)
        for (let k = 0; k < 4; k++)
          if (Math.hypot(i - 3.1, j - 2.7, k - 3.1) < 1.8) b.set(x * 4 + i, 4 + j, 20 + k, 0)
  }
  return {
    seed,
    bodies: [b],
    start: [0, 9.62, 15],
    q: axis(X, (-28 * Math.PI) / 180),
    fov: 77.2,
    sun: unit([-0.38, 1, 0.25]),
    sky: [0.69, 0.81, 1],
    air: 1,
    nav: [],
  }
}
export function labCut(b, after = true) {
  const edits = []
  for (let i = 0; i < 8; i++)
    for (let j = 0; j < 4; j++)
      for (let k = 0; k < 4; k++) {
        const m = i >= 4 ? (after ? 5 : 0) : after && Math.hypot(i - 1.5, j - 1.5, k - 3.3) < 2 ? 0 : 1
        edits.push([24 + i, 8 + j, 16 + k, m])
      }
  return patch(b, edits)
}
