import { Body } from '../world/grid.js'
import { Y, rot, sub, len } from '../world/math.js'
// Example of a self-contained playable extension. Local +Y is the normal
// of the lit face. Grab and rotate the plate to change the direction of down.
export const gravityModule = {
  models: {
    gravity(p, q) {
      const b = new Body('gravity', p, 0.15, q)
      Object.assign(b, { name: 'Гравиплита', frozen: true, fieldRadius: 9, fieldG: 8 })
      b.box(-8, -2, -8, 8, 1, 8, 8)
      b.box(-7, 1, -7, 7, 2, 7, 6)
      for (let x = -7; x < 7; x++)
        for (let z = -7; z < 7; z++) {
          const d = Math.hypot(x + 0.5, z + 0.5)
          if (
            (d > 5 && d < 6) ||
            (Math.abs(x + 0.5) < 1 && z < 4) ||
            (z === Math.floor(Math.abs(x + 0.5)) - 4 && Math.abs(x + 0.5) < 4)
          )
            b.set(x, 1, z, 10)
        }
      return b
    },
  },
  edited(game, { updates }) {
    for (const [b] of updates) if (b.kind === 'gravity' && !b.get(0, 1, 0)) b.flash = 1
  },
}
