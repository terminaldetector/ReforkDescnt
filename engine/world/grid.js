import { leafAt, contactTree, summary } from './detail.js'
import { O, I, add, sub, mul, rot, inv, len, clamp } from './math.js'
// Albedo in sRGB, resistance, relative density, emission.
export const palette = [
  ['Пустота', '000000', 0, 0],
  ['Сланец', '565470', 2, 2.4],
  ['Базальт', '39374e', 3, 3],
  ['Песчаник', 'c5734e', 1, 1.8],
  ['Охра', 'f09a61', 1, 1.6],
  ['Глина', '944741', 1, 2],
  ['Сталь', '485976', 3, 4],
  ['Керамика', 'e9e9d8', 2, 2],
  ['Графит', '20293d', 3, 3],
  ['Сигнальный', 'ff5923', 2, 2],
  ['Ион', '63ffed', 1, 1, 1],
  ['Лава', 'ff5e30', 1, 1, 1],
  ['Реголит', 'c8c1ad', 1, 2],
  ['Пепел', '96939a', 2, 2],
  ['Лёд', '73bfce', 1, 1],
  ['Вольфрам', '292331', 4, 5],
  ['Плазма', 'ff2962', 1, 1, 1],
  ['Золото', 'ffc455', 2, 2],
  ['Белый свет', 'fff5cc', 1, 1, 1],
  ['Малахит', '267f82', 1, 1],
  ['Умбра', '743a36', 2, 2],
]
export const key = (x, y, z) => (x >> 4) + 8 + 16 * ((y >> 4) + 8) + 256 * ((z >> 4) + 8)
export const base = (k) => [((k % 16) - 8) * 16, (((k >> 4) % 16) - 8) * 16, ((k >> 8) - 8) * 16]
export const index = (x, y, z) => (x & 15) + 16 * (y & 15) + 256 * (z & 15)
export const valid = (x, y, z) => x >= -128 && y >= -128 && z >= -128 && x < 128 && y < 128 && z < 128
export class Body {
  constructor(kind, p = O, s = 1, q = I) {
    Object.assign(this, {
      kind,
      p,
      s,
      q,
      v: O,
      w: O,
      chunks: new Map(),
      dirty: new Set(),
      changed: new Set(),
      mass: 0,
      nodes: 0,
      revision: 0,
      lo: [128, 128, 128],
      hi: [-128, -128, -128],
      hp: 100,
    })
  }
  local(p) {
    return mul(rot(inv(this.q), sub(p, this.p)), 1 / this.s)
  }
  world(p) {
    return add(this.p, rot(this.q, mul(p, this.s)))
  }
  get(x, y, z) {
    return valid(x, y, z) ? this.chunks.get(key(x, y, z))?.data[index(x, y, z)] || 0 : 0
  }
  tree(x, y, z) {
    if (!valid(x, y, z)) return 0
    const c = this.chunks.get(key(x, y, z)),
      j = index(x, y, z)
    return c?.trees?.get(j) ?? c?.data[j] ?? 0
  }
  set(x, y, z, m, edit = false) {
    if (!valid(x, y, z)) return
    const k = key(x, y, z),
      i = index(x, y, z)
    let c = this.chunks.get(k)
    const old = c?.data[i] || 0
    const previous = c?.trees?.get(i)
    if ((previous ?? old) === m) return
    if (!c) {
      c = { data: new Uint8Array(4096), count: 0 }
      this.chunks.set(k, c)
    }
    if (previous || Array.isArray(m)) {
      const before = summary(previous ?? old, palette),
        after = summary(m, palette)
      this.nodes += after.n - before.n
      this.mass += (after.density - before.density) * this.s ** 3
      if (Array.isArray(m)) {
        c.trees ??= new Map()
        c.trees.set(i, m)
        m = after.m
      } else c.trees.delete(i)
    } else this.mass += (palette[m][3] - palette[old][3]) * this.s ** 3
    c.data[i] = m
    c.count += Number(!!m) - Number(!!old)
    if (!c.count) this.chunks.delete(k)
    if (m) {
      this.lo[0] = Math.min(this.lo[0], x)
      this.lo[1] = Math.min(this.lo[1], y)
      this.lo[2] = Math.min(this.lo[2], z)
      this.hi[0] = Math.max(this.hi[0], x + 1)
      this.hi[1] = Math.max(this.hi[1], y + 1)
      this.hi[2] = Math.max(this.hi[2], z + 1)
    }
    this.revision++
    this.dirty.add(k)
    if (edit) this.changed.add(k)
  }
  box(x, y, z, X, Y, Z, m) {
    for (let i = x; i < X; i++) for (let j = y; j < Y; j++) for (let k = z; k < Z; k++) this.set(i, j, k, m)
  }
}
// Parameter t is measured in world units. Re-enter voxel DDA exactly at the next occupied brick.
export function cast(b, p, d, limit = 1e5) {
  if (!b.chunks.size) return null
  const a = b.local(p),
    v = mul(rot(inv(b.q), d), 1 / b.s)
  let t = 0,
    end = limit,
    side = 0
  for (let j = 0; j < 3; j++) {
    if (Math.abs(v[j]) < 1e-10) {
      if (a[j] < b.lo[j] || a[j] >= b.hi[j]) return null
      v[j] = 1e-12
    }
    const x = (b.lo[j] - a[j]) / v[j],
      y = (b.hi[j] - a[j]) / v[j]
    if (Math.min(x, y) > t) {
      t = Math.min(x, y)
      side = j
    }
    end = Math.min(end, Math.max(x, y))
  }
  if (end <= t) return null
  let cell = add(a, mul(v, t + 1e-8)).map(Math.floor)
  while (t < end) {
    const c = b.chunks.get(key(...cell)),
      idx = index(...cell)
    const tree = c?.trees?.get(idx)
    const leaf = tree ? leafAt(tree, cell, add(a, mul(v, t + 1e-8))) : null
    const m = leaf ? leaf.m : c?.data[idx]
    if (m) {
      const n = [0, 0, 0]
      n[side] = -Math.sign(v[side])
      return { b, t, m, n, cell, edge: leaf?.size || 1, point: add(p, mul(d, t)), normal: rot(b.q, n) }
    }
    let next = Infinity
    for (let j = 0; j < 3; j++) {
      const h = leaf
        ? leaf.min[j] + (v[j] > 0 ? leaf.size : 0)
        : c
          ? cell[j] + (v[j] > 0)
          : ((cell[j] >> 4) + (v[j] > 0)) * 16
      const u = (h - a[j]) / v[j]
      if (u < next) {
        next = u
        side = j
      }
    }
    t = Math.max(next, t + 1e-10)
    cell = add(a, mul(v, t + 1e-8)).map(Math.floor)
  }
  return null
}
export function ray(bodies, p, d, limit, skip) {
  let hit = null
  for (const b of bodies)
    if (b !== skip) {
      const h = cast(b, p, d, limit)
      if (h) {
        limit = h.t
        hit = h
      }
    }
  return hit
}
export function contact(b, p, r) {
  const a = b.local(p),
    s = r / b.s
  for (let i = 0; i < 3; i++) if (a[i] + s <= b.lo[i] || a[i] - s >= b.hi[i]) return null
  let depth = 0,
    n = null
  for (let x = Math.floor(a[0] - s); x < a[0] + s; x++)
    for (let y = Math.floor(a[1] - s); y < a[1] + s; y++)
      for (let z = Math.floor(a[2] - s); z < a[2] + s; z++)
        if (b.get(x, y, z)) {
          const tree = b.nodes ? b.tree(x, y, z) : null
          if (Array.isArray(tree)) {
            const hit = contactTree(tree, [x, y, z], 1, a, s)
            if (hit && hit.depth > depth) {
              depth = hit.depth
              n = hit.n
            }
            continue
          }
          let delta = sub(a, [clamp(a[0], x, x + 1), clamp(a[1], y, y + 1), clamp(a[2], z, z + 1)]),
            l = len(delta)
          if (s - l > depth) {
            depth = s - l
            n = l ? mul(delta, 1 / l) : [0, 1, 0]
          }
        }
  return n && { depth: depth * b.s, n: rot(b.q, n) }
}
export function patch(b, edits) {
  const undo = []
  for (const [x, y, z, m] of edits) {
    const old = b.tree(x, y, z)
    if (old !== m && valid(x, y, z)) {
      undo.push([x, y, z, old])
      b.set(x, y, z, m, true)
    }
  }
  return undo.reverse()
}
