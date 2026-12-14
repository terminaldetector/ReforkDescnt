import { Body, base, palette } from '../world/grid.js'
import { O } from '../world/math.js'
const maxBytes = 8 * 1024 * 1024
// Java edition, named compound root. Length and element limits are checked
// before allocating containers, including for gzip input.
export function parseTag(bytes) {
  const data = new DataView(bytes.buffer, bytes.byteOffset, bytes.byteLength)
  let i = 0,
    budget = 400000
  const read = (method, n) => {
    const a = data[method](i)
    i += n
    return a
  }
  const byte = () => read('getUint8', 1),
    int = () => read('getInt32', 4)
  function word() {
    const n = read('getUint16', 2)
    if (i + n > bytes.length) throw Error('NBT • строка')
    const s = new TextDecoder().decode(bytes.subarray(i, i + n))
    i += n
    return s
  }
  function tag(type, depth) {
    if (depth > 32 || --budget < 0) throw Error('NBT • превышен лимит')
    switch (type) {
      case 1:
        return read('getInt8', 1)
      case 2:
        return read('getInt16', 2)
      case 3:
        return int()
      case 4:
        return read('getBigInt64', 8).toString()
      case 5:
        return read('getFloat32', 4)
      case 6:
        return read('getFloat64', 8)
      case 8:
        return word()
      case 10: {
        const obj = Object.create(null)
        for (let id = byte(); id; id = byte()) obj[word()] = tag(id, depth + 1)
        return obj
      }
      case 7:
      case 9:
      case 11:
      case 12: {
        const id = type === 9 ? byte() : type === 7 ? 1 : type === 11 ? 3 : 4,
          n = int()
        if (n < 0 || n > budget) throw Error('NBT • размер списка')
        return Array.from({ length: n }, () => tag(id, depth + 1))
      }
      default:
        throw Error('NBT • неизвестный тег')
    }
  }
  if (byte() !== 10) throw Error('Ожидался составной тег NBT')
  word()
  return tag(10, 0)
}
function material(name) {
  if (typeof name !== 'string') throw Error('Палитра без Name')
  if (/:air$|:cave_air$/.test(name)) return 0
  for (const [re, id] of [
    [/sea_lantern|glowstone|light|lamp/, 10],
    [/copper|orange/, 9],
    [/gold|yellow/, 17],
    [/redstone|magma/, 11],
    [/glass|ice|diamond/, 14],
    [/iron|quartz|white/, 7],
    [/brick|red_/, 5],
    [/wood|planks/, 3],
    [/black|obsidian/, 8],
    [/stone|rock/, 1],
  ])
    if (re.test(name)) return id
  return 6
}
function asProp(cells, scale, name) {
  if (!cells.length || cells.length > 524288) throw Error('Пустой объект или более 524288 вокселей')
  const lo = [256, 256, 256],
    hi = [-256, -256, -256]
  for (const p of cells)
    for (let i = 0; i < 3; i++) {
      if (!Number.isInteger(p[i])) throw Error('Координата')
      lo[i] = Math.min(lo[i], p[i])
      hi[i] = Math.max(hi[i], p[i])
    }
  if (hi.some((v, i) => v - lo[i] > 255)) throw Error('Сторона больше 256 ячеек')
  const pivot = lo.map((x, i) => Math.ceil((x + hi[i]) / 2))
  const b = new Body('import', O, scale)
  for (const [x, y, z, m] of cells) b.set(x - pivot[0], y - pivot[1], z - pivot[2], m)
  b.name = name
  b.frozen = true
  b.sourceOrigin = pivot
  return b
}
export function fromShape(data, scale = 0.35) {
  const s = data.shape || data
  if (!Array.isArray(s.palette) || s.palette.length > 2048) throw Error('Палитра Ungravity')
  const lut = s.palette.map((entry) => material(entry.Name))
  const cells = [],
    seen = new Set()
  if (s.format === 2) {
    if (
      !Array.isArray(s.positions) ||
      !Array.isArray(s.states) ||
      s.positions.length !== s.states.length ||
      s.positions.length > 32768
    )
      throw Error('Число ячеек BodyShapeCodec')
    for (let i = 0; i < s.positions.length; i++) {
      const k = s.positions[i],
        mat = lut[s.states[i]]
      const p = [k & 255, (k >> 8) & 255, k >> 16].map((x) => x - 32)
      if (
        !Number.isInteger(k) ||
        k < 0 ||
        k > 0xffffff ||
        p.some((x) => x >= 128) ||
        seen.has(k) ||
        !Number.isInteger(s.states[i]) ||
        !mat
      )
        throw Error('Недопустимая ячейка BodyShapeCodec')
      seen.add(k)
      if (!s.masks) cells.push([...p, mat])
      else {
        // Optional decimal strings use the Ungravity MicroGrid y,z,x bit order.
        if (typeof s.masks[i] !== 'string' || s.masks[i].length > 22) throw Error('Маска MicroGrid')
        const mask = BigInt.asUintN(64, BigInt(s.masks[i]))
        for (let j = 0; j < 64; j++)
          if (mask & (1n << BigInt(j))) {
            if (cells.length >= 524288) throw Error('Слишком много микровокселей')
            cells.push([p[0] * 4 + (j & 3), p[1] * 4 + (j >> 4), p[2] * 4 + ((j >> 2) & 3), mat])
          }
      }
    }
  } else if (Array.isArray(s.blocks)) {
    for (const { pos, state } of s.blocks) {
      if (
        !Array.isArray(pos) ||
        pos.length !== 3 ||
        pos.some((x) => !Number.isInteger(x) || x < 0 || x > 255) ||
        !Number.isInteger(state) ||
        lut[state] === undefined
      )
        throw Error('Ячейка структуры')
      if (lut[state]) cells.push([...pos, lut[state]])
    }
  } else throw Error('Нужен снимок shape формата 2 или структура NBT')
  return asProp(cells, s.masks ? scale / 4 : scale, 'Импорт Ungravity')
}
const rgb = palette.map(([_, s]) => [0, 2, 4].map((i) => parseInt(s.slice(i, i + 2), 16)))
function nearestColor(col) {
  let best = Infinity,
    index = 6
  for (let i = 1; i < rgb.length; i++) {
    const d = rgb[i].reduce((r, x, j) => r + (x - col[j]) ** 2, 0)
    if (d < best) {
      best = d
      index = i
    }
  }
  return index
}
function fromVox(bytes, scale) {
  const v = new DataView(bytes.buffer, bytes.byteOffset, bytes.byteLength)
  const uint = (i) => v.getUint32(i, true)
  let cells,
    lut = Array.from({ length: 256 }, (_, i) =>
      nearestColor(
        [5 - Math.floor((i - 1) / 36), 5 - (Math.floor((i - 1) / 6) % 6), 5 - ((i - 1) % 6)].map(
          (a) => a * 51,
        ),
      ),
    )
  for (let i = 8; i < bytes.length; ) {
    const key = String.fromCharCode(...bytes.slice(i, i + 4)),
      n = uint(i + 4)
    i += 12
    if (i + n > bytes.length) throw Error('Неполный VOX')
    if (key === 'XYZI' && !cells) {
      const count = uint(i)
      if (count > 524288 || count * 4 + 4 !== n) throw Error('Объём VOX')
      cells = []
      for (let j = i + 4; j < i + n; j += 4) cells.push([bytes[j], bytes[j + 2], -bytes[j + 1], bytes[j + 3]])
    }
    if (key === 'RGBA' && n === 1024)
      for (let j = 1; j <= 255; j++) lut[j] = nearestColor(bytes.subarray(i + (j - 1) * 4, i + j * 4))
    i += n
  }
  if (!cells) throw Error('В VOX нет модели')
  for (const cell of cells) cell[3] = lut[cell[3]]
  return asProp(cells, scale, 'Импорт VOX')
}
export async function decodeModel(file, scale = 0.2) {
  if (file.size > maxBytes || !Number.isFinite(scale) || scale < 0.05 || scale > 1)
    throw Error('Размер файла или масштаб')
  let bytes = new Uint8Array(await file.arrayBuffer())
  if (bytes[0] === 31 && bytes[1] === 139) {
    const reader = file.stream().pipeThrough(new DecompressionStream('gzip')).getReader()
    const out = new Uint8Array(maxBytes)
    let n = 0
    while (true) {
      const { done, value } = await reader.read()
      if (done) break
      if (n + value.length > maxBytes) {
        await reader.cancel()
        throw Error('NBT больше 8 МиБ')
      }
      out.set(value, n)
      n += value.length
    }
    bytes = out.subarray(0, n)
  }
  if (String.fromCharCode(...bytes.subarray(0, 4)) === 'VOX ') return fromVox(bytes, scale)
  const tag = bytes[0] === 10 ? parseTag(bytes) : JSON.parse(new TextDecoder().decode(bytes))
  return fromShape(tag, scale)
}
// Single-model MagicaVoxel 150. The grid is local (no world transform).
export function encodeVox(body) {
  const lo = [128, 128, 128],
    hi = [-128, -128, -128]
  const count = Array.from(body.chunks.values()).reduce((s, c) => s + c.count, 0)
  if (!count) throw Error('Пустое тело')
  const bytes = new Uint8Array(72 + count * 4 + 1024)
  const view = new DataView(bytes.buffer)
  function uint(pos, n) {
    view.setUint32(pos, n, true)
  }
  function header(pos, name, size, children = 0) {
    bytes.set(new TextEncoder().encode(name), pos)
    uint(pos + 4, size)
    uint(pos + 8, children)
  }
  bytes.set([86, 79, 88, 32])
  uint(4, 150)
  header(8, 'MAIN', 0, bytes.length - 20)
  header(20, 'SIZE', 12)
  header(44, 'XYZI', 4 + count * 4)
  uint(56, count)
  let offset = 60
  for (const [k, c] of body.chunks) {
    const origin = base(k)
    for (let i = 0; i < 4096; i++) {
      const m = c.data[i]
      if (!m) continue
      const x = origin[0] + (i & 15),
        y = origin[1] + ((i >> 4) & 15),
        z = origin[2] + (i >> 8)
      const pos = [x + 128, 127 - z, y + 128]
      for (let j = 0; j < 3; j++) {
        lo[j] = Math.min(lo[j], pos[j])
        hi[j] = Math.max(hi[j], pos[j])
        bytes[offset++] = pos[j]
      }
      bytes[offset++] = m
    }
  }
  for (let j = 0; j < 3; j++) uint(32 + 4 * j, hi[j] - lo[j] + 1)
  for (let i = 60; i < offset; i += 4) for (let j = 0; j < 3; j++) bytes[i + j] -= lo[j]
  header(offset, 'RGBA', 1024)
  for (let i = 1; i < rgb.length; i++) bytes.set([...rgb[i], 255], offset + 12 + (i - 1) * 4)
  return bytes
}
