import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { gzipSync } from 'node:zlib'
import { Game, idle } from '../sandbox/game.js'
import { foundry } from '../sandbox/foundry.js'
import { trial, microscope } from '../sandbox/trial.js'
import { model } from '../sandbox/models.js'
import { Body, cast, base, key } from '../world/grid.js'
import { save, restore } from '../world/save.js'
import { mapping, pathRay } from '../world/space.js'
import { Y, X, F, Z, I, O, axis, rot, len, sub, add, mul, quat } from '../world/math.js'
import { transit, field } from '../sim/physics.js'
import { Extensions } from '../sim/extensions.js'
import { brush, changeSet, carve } from '../sim/destruction.js'
import { fromShape, decodeModel, encodeVox } from '../bridge/formats.js'
import { skipPages, buildTree } from '../render/tree.js'
const near = (a, b) => assert(len(sub(a, b)) < 1e-6, JSON.stringify([a, b]))
const empty = () => ({ bodies: [], start: O, q: I, air: 0, seed: 1 })
const a = model('gate', [0, 0, -6]),
  b = model('gate', [40, 0, 0], quat(axis(Y, Math.PI / 2), axis(Z, 0.21)))
const t = mapping(a, b),
  back = mapping(b, a)
const p = [0.3, -0.4, -5.7]
near(back.point(t.point(p)), p)
const cube = model('crate', [0, 0, -6.02])
cube.v = [0, 0, -9]
cube.w = [1, 2, 3]
assert(transit([a, b, cube], cube, [0, 0, -5.97]))
near(cube.v, [9, 0, 0])
near(cube.w, t.direction([1, 2, 3]))
near(rot(cube.q, F), X)
const blocker = model('crate', [40, 0, 0])
blocker.frozen = true
const c = model('core', [0, 0, -6.01])
c.v = F
assert(!transit([a, b, blocker, c], c, [0, 0, -5.99]))
near(c.p, [0, 0, -5.99])
const wall = new Body('wall', [46, 0, 0], 0.25)
wall.fixed = true
wall.box(0, -8, -8, 2, 8, 8, 9)
const bodies = [a, b, wall]
let hit = pathRay(bodies, O, F, 20).hit
near(hit.point, wall.p)
near(hit.d, X)
assert.equal(hit.t, 12)
assert(!pathRay(bodies, O, F, 11.8).hit)
const occluder = model('crate', [0, 0, -3])
assert.equal(pathRay([...bodies, occluder], O, F, 20).hit.b, occluder)
const g = new Game(empty())
g.bodies.push(...bodies)
const held = g.spawn('core')
held.p = [0, 0, -3.15]
g.select(3)
g.action()
g.hold = 9
for (let i = 0; i < 120; i++) g.step()
assert.equal(held.transits, 1)
g.hold = 4
for (let i = 0; i < 120; i++) g.step()
assert.equal(held.transits, 2)
assert.equal(g.held, held)
console.log('PASS portal roundtrip, roll, momentum, blocked exit, occlusion, grab in both directions')
const samples = brush(hit, 1, 'box', 10, true)
assert(samples.length > 0 && samples.length <= 27)
const x = changeSet(bodies, [[wall, samples]])
assert.equal(wall.get(...hit.cell), 10)
x.undo()
assert.equal(wall.get(...hit.cell), 9)
const steel = new Body('plate')
steel.fixed = true
steel.box(-8, -8, -8, 8, 8, 8, 6)
const soft = new Body('soft')
soft.box(-8, -8, -8, 8, 8, 8, 4)
assert(carve(steel, O, 4, O, 0, 0, true).length < carve(soft, O, 4, O, 0, 0, true).length)
const target = new Game(empty())
target.bodies.push(...bodies)
target.select(4)
target.action()
assert(!target.target())
target.undo()
assert.equal(target.target().b, wall)
const slab = new Body('bridge')
slab.fixed = true
slab.box(-16, -10, -10, 0, 10, 10, 6)
slab.box(0, 0, 0, 6, 1, 1, 6)
slab.box(6, -4, -4, 14, 4, 4, 7)
const frag = changeSet([slab], [[slab, [[2, 0, 0, 0]]]])
assert.equal(frag.pieces.length, 1)
assert(frag.pieces[0].revision > 500)
frag.undo()
assert.equal(slab.get(7, 2, 0), 7)
console.log('PASS volume brush, material hardness, remote slice and undo, 500+ voxel fragment')
const ext = new Extensions().register('example', {
  afterStep(game) {
    game.world.components.clock = (game.world.components.clock || 0) + 1
  },
})
const sandbox = new Game(empty(), () => {}, ext)
sandbox.step()
assert.equal(restore(empty, save(sandbox.world)).components.clock, 1)
const local = new Game(empty())
const pad = local.spawn('gravity')
pad.q = axis(Z, -Math.PI / 2)
near(field(local.bodies, pad.p).up, X)
pad.set(0, 1, 0, 0, true)
assert.equal(field(local.bodies, pad.p).g, 0)
const seed = new Uint16Array(4096)
seed[0] = 1
seed[2049] = 2
const skip = skipPages(seed)
assert.equal(skip[0], 1)
assert.equal(skip[2049], 2)
assert.equal(skip[4095], 0x8007)
assert.equal(
  buildTree(
    Array.from({ length: 128 }, (_, i) => model('core', [i * 3, 0, 0])),
    O,
  ).count,
  255,
)
console.log('PASS extension state, oriented gravity, octree skips and 128-body BVH')
const sample = readFileSync(new URL('../examples/airlock.json', import.meta.url))
const imported = await decodeModel(new Blob([sample]))
assert(!imported.get(0, 0, 0))
assert.equal(imported.get(5, 0, 2), 9)
const copy = await decodeModel(new Blob([encodeVox(imported)]))
assert.deepEqual(encodeVox(imported), encodeVox(copy))
assert(Math.abs(copy.mass - imported.mass) < 1e-6)
const snapshot = JSON.parse(sample).shape
snapshot.positions[0] = snapshot.positions[1]
assert.throws(() => fromShape(snapshot))
// Exercise compressed Java NBT with the packed coordinates used by BodyShapeCodec.
const word = (s) => [0, s.length, ...Buffer.from(s)],
  int = (i) => [(i >>> 24) & 255, (i >>> 16) & 255, (i >>> 8) & 255, i & 255]
const k = 32 | (32 << 8) | (32 << 16)
const nbt = Buffer.from([
  10,
  0,
  0,
  10,
  ...word('shape'),
  3,
  ...word('format'),
  ...int(2),
  9,
  ...word('palette'),
  10,
  ...int(1),
  8,
  ...word('Name'),
  ...word('minecraft:iron_block'),
  0,
  11,
  ...word('positions'),
  ...int(1),
  ...int(k),
  11,
  ...word('states'),
  ...int(1),
  ...int(0),
  0,
  0,
])
const prop = await decodeModel(new Blob([gzipSync(nbt)]))
assert.equal(prop.get(0, 0, 0), 7)
const micro = fromShape({
  format: 2,
  positions: [k],
  states: [0],
  palette: [{ Name: 'test:iron' }],
  masks: ['-2'],
})
assert.equal(micro.revision, 63)
assert.equal(micro.get(-2, -2, -2), 0)
const vox = Buffer.alloc(64)
vox.write('VOX ')
vox.writeUInt32LE(150, 4)
vox.write('MAIN', 8)
vox.writeUInt32LE(44, 16)
vox.write('SIZE', 20)
vox.writeUInt32LE(12, 24)
for (let i = 32; i < 44; i += 4) vox.writeUInt32LE(1, i)
vox.write('XYZI', 44)
vox.writeUInt32LE(8, 48)
vox.writeUInt32LE(1, 56)
vox[63] = 2
assert.equal((await decodeModel(new Blob([vox]))).revision, 1)
console.log('PASS JSON, compressed NBT, MicroGrid, VOX and invalid shape rejection')
const factory = foundry(),
  s = new Game(factory)
for (const step of trial(s)) {
}
assert.equal(s.actor.transits, 1)
assert(s.actor.p[0] > 125)
const data = save(factory),
  restored = restore(foundry, data)
const bay = restored.bodies.find((b) => b.kind === 'vault')
assert(bay.changed.size > 0)
assert(!cast(bay, [67, 178, -149], X, 50))
const second = foundry(2804)
assert.notDeepEqual(factory.bodies[4].p, second.bodies[4].p)
assert.equal(factory.bodies[12].mass, restored.bodies[12].mass)
console.log('PASS procedural seed and trial, restored breach through two bulkheads')

const demo = new Game(second)
const initial = demo.target().t
let deepest = 0
for (const tick of microscope(demo)) {
  if (demo.depth === 12) deepest = Math.max(deepest, demo.target().t - initial)
}
assert(Math.abs(deepest - (14 * 0.16) / 4096) < 1e-8)
const reloaded = new Game(restore(foundry, save(second)))
assert(Math.abs(reloaded.target().t - initial - (12 * 0.16) / 4096) < 1e-8)
console.log('PASS microscope replay, 14-leaf cut and undo to 12 leaves after reload')
