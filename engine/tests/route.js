import { Game } from '../sandbox/game.js'
import { tour } from '../sandbox/tour.js'
import { orbit } from '../sandbox/orbit.js'
import { save, restore } from '../world/save.js'
import { cast } from '../world/grid.js'
import { F } from '../world/math.js'
import assert from 'node:assert/strict'
const g = new Game(orbit())
for (const frame of tour(g)) {
}
const data = save(g.world)
const restored = restore(orbit, data)
assert(!cast(restored.bodies[2], g.cam.p, F, 38))
assert(restored.bodies.some((b) => b.kind === 'drone'))
console.log('PASS route and reload, save bytes', data.length)
import { fits } from '../sim/physics.js'
import { model } from '../sandbox/models.js'
const ship = model('glider', [190.32, 216.28, -260])
for (let z = -260; z > -306; z -= 0.15) {
  ship.p = [190.32, 216.28, z]
  assert(fits([restored.bodies[2]], ship), 'blocked at ' + z)
}
console.log('PASS glider clearance across restored bore')
