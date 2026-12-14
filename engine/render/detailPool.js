import { NODE_LIMIT } from '../world/detail.js'
// References 256..65255 address rows of 8 unsigned 16-bit child references.
export class DetailPool {
  constructor(g, program) {
    this.g = g
    g.activeTexture(g.TEXTURE4)
    g.bindTexture(g.TEXTURE_2D, g.createTexture())
    for (const p of [g.TEXTURE_MIN_FILTER, g.TEXTURE_MAG_FILTER]) g.texParameteri(g.TEXTURE_2D, p, g.NEAREST)
    g.texStorage2D(g.TEXTURE_2D, 1, g.R16UI, 1024, 512)
    g.uniform1i(g.getUniformLocation(program, 'octants'), 4)
    this.rows = new Uint16Array(1024 * 512)
    this.buffer = new Uint16Array(4096)
    this.reset()
  }
  reset() {
    this.free = Array.from({ length: NODE_LIMIT }, (_, i) => NODE_LIMIT - 1 - i)
    this.pending = new Set()
  }
  drop(table, k) {
    for (const slot of table.slots.get(k) || []) this.free.push(slot)
    table.slots.delete(k)
  }
  page(table, k, chunk) {
    this.buffer.set(chunk.data)
    if (!chunk.trees?.size) return this.buffer
    const slots = []
    table.slots.set(k, slots)
    const encode = (tree) => {
      if (typeof tree === 'number') return tree
      const slot = this.free.pop()
      if (slot == null) throw Error('Лимит детализации')
      slots.push(slot)
      for (let j = 0; j < 8; j++) this.rows[8 * slot + j] = encode(tree[j])
      this.pending.add(slot >> 7)
      return 256 + slot
    }
    for (const [idx, tree] of chunk.trees) this.buffer[idx] = encode(tree)
    return this.buffer
  }
  flush() {
    if (!this.pending.size) return
    const g = this.g
    g.activeTexture(g.TEXTURE4)
    for (const i of this.pending)
      g.texSubImage2D(
        g.TEXTURE_2D,
        0,
        0,
        i,
        1024,
        1,
        g.RED_INTEGER,
        g.UNSIGNED_SHORT,
        this.rows.subarray(i * 1024, (i + 1) * 1024),
      )
    this.pending.clear()
  }
}
