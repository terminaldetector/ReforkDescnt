import { add, sub, mul, len, clamp } from './math.js'
export const DETAIL_BITS = 12,
  NODE_LIMIT = 65000
// Persistent sparse octrees. A numeric leaf fills its entire volume.
// An edit only clones the path to one leaf, and uniform siblings coalesce.
const stats = new WeakMap()
export function summary(tree, palette) {
  if (typeof tree === 'number') return { m: tree, n: 0, density: palette[tree][3] }
  if (stats.has(tree)) return stats.get(tree)
  const s = { m: 0, n: 1, density: 0 }
  for (const child of tree) {
    const v = summary(child, palette)
    s.m ||= v.m
    s.n += v.n
    s.density += v.density / 8
  }
  stats.set(tree, s)
  return s
}
export function writeLeaf(tree, x, y, z, depth, material, paint = false) {
  if (!depth) {
    if (paint && Array.isArray(tree)) return merge(tree.map((t) => writeLeaf(t, x, y, z, 0, material, true)))
    if (paint ? !tree : material && tree) return tree
    return material
  }
  const half = 1 << (depth - 1),
    index = +!!(x & half) + 2 * !!(y & half) + 4 * !!(z & half)
  const list = Array.isArray(tree) ? tree.slice() : Array(8).fill(tree)
  const old = list[index]
  list[index] = writeLeaf(old, x, y, z, depth - 1, material, paint)
  if (list[index] === old) return tree
  return merge(list)
}
function merge(list) {
  return typeof list[0] === 'number' && list.every((v) => v === list[0]) ? list[0] : list
}
export function leafAt(tree, cell, p) {
  let min = cell,
    size = 1
  while (Array.isArray(tree)) {
    size *= 0.5
    const x = +(p[0] >= min[0] + size),
      y = +(p[1] >= min[1] + size),
      z = +(p[2] >= min[2] + size)
    tree = tree[x + 2 * y + 4 * z]
    min = add(min, mul([x, y, z], size))
  }
  return { min, size, m: tree }
}
export function walkLeaves(tree, min, edge, callback) {
  if (!Array.isArray(tree)) {
    if (tree) callback(min, edge, tree)
    return
  }
  const r = edge * 0.5
  for (let i = 0; i < 8; i++)
    if (tree[i]) walkLeaves(tree[i], add(min, [(i & 1) * r, ((i >> 1) & 1) * r, (i >> 2) * r]), r, callback)
}
export function contactTree(tree, min, edge, p, r) {
  if (!tree) return
  const d = sub(
      p,
      p.map((x, j) => clamp(x, min[j], min[j] + edge)),
    ),
    l = len(d)
  if (l >= r) return
  if (typeof tree === 'number') {
    if (l > 0) return { n: mul(d, 1 / l), depth: r - l }
    const gaps = p.map((v, i) => Math.min(v - min[i], min[i] + edge - v))
    const j = gaps.indexOf(Math.min(...gaps)),
      n = [0, 0, 0]
    n[j] = p[j] < min[j] + edge * 0.5 ? -1 : 1
    return { n, depth: r + gaps[j] }
  }
  let best
  const s = edge * 0.5
  for (let i = 0; i < 8; i++)
    if (tree[i]) {
      const h = contactTree(tree[i], add(min, [(i & 1) * s, ((i >> 1) & 1) * s, (i >> 2) * s]), s, p, r)
      if (h && (!best || h.depth > best.depth)) best = h
    }
  return best
}
export function brushCenter(hit, depth) {
  const scale = 1 << depth
  const local = hit.b.local(hit.point)
  return local.map((x, i) => Math.floor((x - hit.n[i] * 1e-8) * scale))
}
export function refineBrush(hit, depth, size, shape, material, paint) {
  const b = hit.b,
    scale = 1 << depth,
    map = new Map()
  const aim = brushCenter(hit, depth)
  const center = material && !paint ? add(aim, mul(hit.n, size + 1)) : aim
  for (let i = -size; i <= size; i++)
    for (let j = -size; j <= size; j++)
      for (let k = -size; k <= size; k++) {
        if (shape === 'sphere' && i * i + j * j + k * k > (size + 0.25) ** 2) continue
        const p = add(center, [i, j, k]),
          cell = p.map((u) => u >> depth)
        if (cell.some((v) => v < -128 || v > 127)) continue
        const id = cell[0] + 256 * cell[1] + 65536 * cell[2]
        const old = map.get(id)?.[3] ?? b.tree(...cell)
        const next = writeLeaf(old, ...p, depth, material, paint)
        if (next !== old) map.set(id, [...cell, next])
      }
  return [...map.values()]
}
