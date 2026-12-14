import { X, Y, Z, rot, mul, add, sub, inv, len } from '../world/math.js'
import { BODY_LIMIT } from '../world/space.js'
// A preorder stackless BVH. Node.w is the first index outside the subtree.
// Rotated bounds are conservative. The leaf test is in the body's exact local frame.
export function buildTree(bodies, eye) {
  const data = new Float32Array(2 * BODY_LIMIT * 32)
  const bounds = bodies.map((b, i) => {
    const center = add(sub(b.p, eye), rot(b.q, mul(add(b.hi, b.lo), b.s * 0.5)))
    const extent = mul(sub(b.hi, b.lo), b.s * 0.5),
      q = inv(b.q)
    const basis = [X, Y, Z].map((a) => rot(q, a))
    const size = basis.map((a) => a.reduce((s, n, j) => s + Math.abs(n * extent[j]), 0.003))
    const row = 32 * i
    data.set([...sub(b.p, eye), 1 / b.s, ...b.lo, b.flash || 0, ...b.hi, 0], row)
    basis.forEach((v, j) => data.set(v, row + 12 + 4 * j))
    return { i, center, lo: sub(center, size), hi: add(center, size) }
  })
  let count = 0
  function node(items) {
    const k = 32 * count++ + 24
    const low = [Infinity, Infinity, Infinity],
      high = low.map(() => -Infinity)
    for (const item of items)
      for (let i = 0; i < 3; i++) {
        low[i] = Math.min(low[i], item.lo[i])
        high[i] = Math.max(high[i], item.hi[i])
      }
    if (items.length > 1) {
      const spans = sub(high, low),
        axis = spans.indexOf(Math.max(...spans))
      items.sort((a, b) => a.center[axis] - b.center[axis])
      const m = items.length >> 1,
        left = items.slice(0, m),
        right = items.slice(m)
      if (len(left[0].center) < len(right[0].center)) {
        node(left)
        node(right)
      } else {
        node(right)
        node(left)
      }
    }
    data.set([...low, count, ...high, items.length === 1 ? items[0].i : -1], k)
  }
  if (bounds.length) node(bounds)
  return { data, count }
}
// Flatten the empty octree leaves into the page table, so a ray need not
// descend from the root each time. 0x8000 | log2(edge in voxels).
export function skipPages(pages) {
  const out = pages.slice()
  function visit(x, y, z, n, depth) {
    const k = x + 16 * y + 256 * z
    if (n === 1) {
      if (!pages[k]) out[k] = 0x8004
      return !pages[k]
    }
    let empty = true
    for (let i = 0; i < 8; i++)
      if (
        !visit(
          x + ((i & 1) * n) / 2,
          y + (((i >> 1) & 1) * n) / 2,
          z + (((i >> 2) & 1) * n) / 2,
          n / 2,
          depth + 1,
        )
      )
        empty = false
    if (empty)
      for (let j = 0; j < n; j++)
        for (let m = 0; m < n; m++)
          out.fill(0x8000 | (8 - depth), k + j * 16 + m * 256, k + j * 16 + m * 256 + n)
    return empty
  }
  visit(0, 0, 0, 16, 0)
  return out
}
