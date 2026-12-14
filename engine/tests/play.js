import assert from 'node:assert/strict'
import { Game, idle } from '../sandbox/game.js'
import { orbit } from '../sandbox/orbit.js'
import { model } from '../sandbox/models.js'
import { Body, patch, cast } from '../world/grid.js'
import { save, restore } from '../world/save.js'
import { X, Y, Z, F, O, axis, rot, len, sub } from '../world/math.js'
import { fits } from '../sim/physics.js'
import { fracture } from '../sim/fracture.js'
const game = new Game(orbit())
function run(g, n, control = idle) {
  for (let i = 0; i < n; i++) g.step(control)
}
const ship = game.actor
game.board()
assert(game.actor.walk)
run(game, 55, { ...idle, z: 1 })
assert(game.actor.p[2] < 9)
game.board()
assert.equal(game.actor, ship)
const moon = game.bodies[1]
const probe = model('glider', [10, 218, -358])
assert(!fits([moon], probe))
probe.q = axis(F, Math.PI / 2)
assert(fits([moon], probe))
const walker = game.spawn('walker')
game.ai = false
run(game, 120)
assert.equal(game.hp, 100)
game.ai = true
game.god = true
run(game, 160, { ...idle, brake: 12 })
assert.equal(game.hp, 100)
game.god = false
run(game, 300, { ...idle, brake: 12 })
assert(game.deaths > 0 || game.hp < 100)
assert(game.bodies.includes(walker))
console.log('PASS boarding, walking, lunar slot clearance, AI OFF, god mode, walker damage')
function empty(seed = 31) {
  return { seed, start: [0, 0, 0], q: [0, 0, 0, 1], bodies: [], nav: [], air: 0 }
}
const s = new Game(empty())
const prop = s.spawn('crate')
s.select(3)
s.action()
assert.equal(s.held, prop)
run(s, 25, { ...idle, turn: Y })
assert.notEqual(prop.q[1], 0)
s.manipulate()
assert(prop.frozen)
const loaded = restore(empty, save(s.world))
assert.equal(loaded.bodies[0].mass.toFixed(5), prop.mass.toFixed(5))
assert.deepEqual(loaded.bodies[0].q, prop.q)
assert.deepEqual(loaded.bodies[0].p, prop.p)
s.manipulate(true)
assert(!s.bodies.length)
s.undo()
assert(s.bodies.includes(prop))
s.undo()
assert(!s.bodies.length)
const gate1 = s.spawn('gate')
s.actor.q = axis(Y, Math.PI)
const gate2 = s.spawn('gate')
s.actor.q = [0, 0, 0, 1]
run(s, 112, { ...idle, z: 1 })
assert(s.actor.p[2] > 3)
assert.equal(s.notice, 'Переход')
console.log('PASS grab, rotation, freeze, object persistence, deletion, undo, portal transit')
const b = new Body('test')
b.fixed = true
b.box(-12, -12, -12, 1, 1, 1, 1)
b.box(1, 0, 0, 12, 1, 1, 6)
const back = patch(b, [[2, 0, 0, 0]])
const parts = fracture(b, back, 4)
assert.equal(parts.found.length, 1)
assert(!b.get(6, 0, 0))
patch(b, back)
assert.equal(b.get(6, 0, 0), 6)
console.log('PASS detached beam and undo')
