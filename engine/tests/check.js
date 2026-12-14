import assert from 'node:assert/strict'
import { Body, patch, cast, contact } from '../world/grid.js'
import { save, restore } from '../world/save.js'
import { lab, labCut } from '../sandbox/lab.js'
import { X, Y, F, axis, rot } from '../world/math.js'
function fixture(seed = 86) {
  const b = new Body('wall', [12, -14, 40], 0.5, axis(Y, 0.41))
  b.baseId = 0
  b.box(-16, -16, -1, 16, 16, 1, 4)
  b.box(1, 1, -65, 2, 2, -64, 2)
  return { seed, bodies: [b] }
}
const w = fixture(),
  b = w.bodies[0],
  p = b.world([1.5, 1.5, 40]),
  d = rot(b.q, F)
assert.equal(cast(b, p, d).t.toFixed(2), '19.50')
assert(contact(b, b.world([0, 0, 0]), 0.6))
const edits = []
for (let x = -3; x <= 3; x++)
  for (let y = -3; y <= 3; y++) for (let z = -1; z <= 0; z++) edits.push([x, y, z, 0])
const undo = patch(b, edits)
assert.equal(b.changed.size, 8)
assert.equal(cast(b, p, d).m, 2)
const loaded = restore(fixture, save(w)).bodies[0]
assert.equal(cast(loaded, p, d).m, 2)
assert(!contact(loaded, b.world([0, 0, 0]), 0.6))
patch(b, undo)
assert.equal(cast(b, p, d).m, 4)
const l = lab()
labCut(l.bodies[0])
assert.equal(restore(lab, save(l)).bodies[0].get(25, 9, 19), 0)
console.log('PASS rotated DDA, empty gap, 8-chunk breach, collision, restore, undo, lab')
