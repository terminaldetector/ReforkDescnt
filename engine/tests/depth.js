import assert from 'node:assert/strict'
import { Body, cast, contact, palette, patch } from '../world/grid.js'
import { F } from '../world/math.js'
import { writeLeaf, DETAIL_BITS, refineBrush } from '../world/detail.js'
import { save, restore } from '../world/save.js'
import { changeSet } from '../sim/destruction.js'

function plate(seed = 12) {
  const b = new Body('plate')
  b.fixed = true
  b.baseId = 0
  b.set(-1, 0, 0, 6)
  return { seed, bodies: [b] }
}
for (let n = 1; n <= DETAIL_BITS; n++) {
  const world = plate(),
    b = world.bodies[0],
    scale = 1 << n,
    u = 1 / scale
  const p = [-1 + u / 2, u / 2, 2],
    inside = [p[0], p[1], 1 - u / 2]
  const hit = cast(b, p, F)
  assert.equal(hit.t, 1)
  assert(contact(b, inside, u / 4))
  const edits = refineBrush(hit, n, 0, 'box', 0, false)
  const tx = changeSet([b], [[b, edits]])
  assert.equal(b.nodes, n)
  assert.equal(b.mass, palette[6][3] * (1 - u ** 3))
  assert.equal(contact(b, inside, u / 4), null)
  const str = save(world),
    copy = restore(plate, str).bodies[0]
  for (const body of [b, copy]) {
    const h = cast(body, p, F)
    assert.equal(h.t, 1 + u)
    assert.equal(body.nodes, n)
    assert.equal(contact(body, inside, u / 4), null)
    patch(body, refineBrush(h, n, 0, 'box', 6, false))
    assert.equal(body.nodes, 0)
    assert.equal(body.tree(-1, 0, 0), 6)
  }
  tx.undo()
  assert.equal(b.nodes, 0)
  assert.equal(b.mass, 4)
  assert(str.length < 1200)
}
console.log('PASS L1..12 sparse removal, exact volume, DDA, collision, restore and coalescence')
const wall = new Body('edge')
wall.box(-1, -1, 15, 1, 1, 16, 6)
const h = cast(wall, [0, 0, 18], F)
const tx = changeSet([wall], [[wall, refineBrush(h, 12, 1, 'box', 10, false)]])
assert.equal(wall.changed.size, 4)
assert.equal(wall.chunks.size, 8)
assert.equal(cast(wall, [0, 0, 18], F).m, 10)
assert.equal(cast(wall, [0, 0, 18], F).t, 2 - 3 / 4096)
tx.undo()
assert.equal(wall.chunks.size, 4)
assert.equal(wall.nodes, 0)
assert.equal(cast(wall, [0, 0, 18], F).m, 6)
const island = writeLeaf(0, 0, 0, 0, 12, 11)
const large = []
for (let j = 0; j < 5500; j++) large.push([j % 100, Math.floor(j / 100), 1, island])
assert.throws(() => changeSet([wall], [[wall, large]]), /Лимит детализации/)
assert.equal(wall.nodes, 0)
assert.equal(wall.chunks.size, 4)
console.log('PASS L12 additive brush across chunk boundaries, undo, atomic rejection over 65000 nodes')
