import { DetailPool } from './detailPool.js'
import { makeBloom } from './bloom.js'
import { buildTree, skipPages } from './tree.js'
import { sources, lighting } from './emission.js'
import { BODY_LIMIT, linked } from '../world/space.js'
import { X, Y, Z, rot, inv, sub } from '../world/math.js'
import { palette } from '../world/grid.js'
import { fragment } from './light.js'
function matrix(q) {
  return [...rot(q, X), ...rot(q, Y), ...rot(q, Z)]
}
export class Renderer {
  constructor(canvas) {
    const g = (this.g = canvas.getContext('webgl2', {
      alpha: false,
      antialias: false,
      preserveDrawingBuffer: true,
    }))
    if (!g) throw Error('Для запуска нужен WebGL 2')
    let vertex
    const program = (this.program = g.createProgram())
    for (const [type, src] of [
      [
        g.VERTEX_SHADER,
        `#version 300 es
  void main(){gl_Position=vec4(vec2((gl_VertexID<<1)&2,gl_VertexID&2)*2.-1.,0.,1.);}`,
      ],
      [g.FRAGMENT_SHADER, fragment],
    ]) {
      const shader = g.createShader(type)
      g.shaderSource(shader, src)
      g.compileShader(shader)
      if (!g.getShaderParameter(shader, g.COMPILE_STATUS)) throw Error(g.getShaderInfoLog(shader))
      g.attachShader(program, shader)
      if (type === g.VERTEX_SHADER) vertex = shader
    }
    g.linkProgram(program)
    if (!g.getProgramParameter(program, g.LINK_STATUS)) throw Error(g.getProgramInfoLog(program))
    g.useProgram(program)
    const u = (this.u = (name) => g.getUniformLocation(program, name))
    g.uniform4fv(
      u('tint'),
      palette.flatMap(([_, hex, h, d, e]) =>
        [0, 2, 4].map((i) => parseInt(hex.slice(i, i + 2), 16) / 255).concat(e || 0),
      ),
    )
    for (const [i, t] of [g.TEXTURE_3D, g.TEXTURE_2D].entries()) {
      g.activeTexture(g.TEXTURE0 + i)
      g.bindTexture(t, g.createTexture())
      for (const f of [g.TEXTURE_MIN_FILTER, g.TEXTURE_MAG_FILTER]) g.texParameteri(t, f, g.NEAREST)
      if (i) g.texStorage2D(t, 1, g.R16UI, 256, BODY_LIMIT * 16)
      else g.texStorage3D(t, 1, g.R16UI, 256, 256, 256)
    }
    g.uniform1i(u('pool'), 0)
    g.uniform1i(u('pages'), 1)
    g.activeTexture(g.TEXTURE2)
    g.bindTexture(g.TEXTURE_2D, g.createTexture())
    for (const f of [g.TEXTURE_MIN_FILTER, g.TEXTURE_MAG_FILTER]) g.texParameteri(g.TEXTURE_2D, f, g.NEAREST)
    g.texStorage2D(g.TEXTURE_2D, 1, g.RGBA32F, 8, 2 * BODY_LIMIT)
    g.uniform1i(u('tree'), 2)
    this.detail = new DetailPool(g, program)
    this.bloom = makeBloom(g, vertex)
    g.useProgram(program)
    this.reset()
  }
  reset() {
    this.detail.reset()
    this.tables = new Map()
    this.free = Array.from({ length: 4096 }, (_, i) => 4096 - i)
  }
  sync(bodies) {
    const { g, tables, free } = this
    for (const [b, t] of tables)
      if (!bodies.includes(b)) {
        for (const k of t.data) if (k) free.push(k)
        for (const k of t.slots.keys()) this.detail.drop(t, k)
        tables.delete(b)
      }
    for (const [b, t] of tables) for (const k of b.dirty) this.detail.drop(t, k)
    this.uploads = 0
    g.activeTexture(g.TEXTURE0)
    for (const [i, b] of bodies.entries()) {
      let t = tables.get(b)
      if (!t) {
        t = { slots: new Map(), lights: new Map(), data: new Uint16Array(4096) }
        tables.set(b, t)
        for (const k of b.chunks.keys()) b.dirty.add(k)
      }
      let changed = i !== t.i
      for (const k of b.dirty) {
        const c = b.chunks.get(k)
        const emit = sources(c, k)
        if (emit.length) t.lights.set(k, emit)
        else t.lights.delete(k)
        if (c) {
          if (!t.data[k]) {
            if (!free.length) throw Error('Атлас заполнен')
            t.data[k] = free.pop()
            changed = true
          }
          let a = t.data[k] - 1
          g.texSubImage3D(
            g.TEXTURE_3D,
            0,
            (a & 15) * 16,
            ((a >> 4) & 15) * 16,
            (a >> 8) * 16,
            16,
            16,
            16,
            g.RED_INTEGER,
            g.UNSIGNED_SHORT,
            this.detail.page(t, k, c),
          )
          this.uploads++
        } else if (t.data[k]) {
          free.push(t.data[k])
          t.data[k] = 0
          changed = true
        }
      }
      b.dirty.clear()
      if (changed) {
        t.i = i
        g.activeTexture(g.TEXTURE1)
        g.texSubImage2D(
          g.TEXTURE_2D,
          0,
          0,
          i * 16,
          256,
          16,
          g.RED_INTEGER,
          g.UNSIGNED_SHORT,
          skipPages(t.data),
        )
        g.activeTexture(g.TEXTURE0)
      }
    }
  }
  draw(bodies, cam, env) {
    const { g, u } = this
    g.useProgram(this.program)
    this.sync(bodies)
    this.detail.flush()
    const w = g.canvas.width,
      h = g.canvas.height
    g.viewport(0, 0, w, h)
    g.uniform3f(u('lens'), w, h, 2 * Math.tan((cam.fov * Math.PI) / 360))
    g.uniform3fv(u('zenith'), env.up)
    g.uniform3fv(u('sun'), env.sun)
    g.uniform3fv(u('skyColor'), env.sky)
    g.uniform1f(u('air'), env.air)
    g.uniformMatrix3fv(u('view'), false, matrix(cam.q))
    const { data, count } = buildTree(bodies, cam.p)
    g.uniform1i(u('count'), count)
    g.activeTexture(g.TEXTURE2)
    if (count) g.texSubImage2D(g.TEXTURE_2D, 0, 0, 0, 8, count, g.RGBA, g.FLOAT, data.subarray(0, count * 32))
    const gates = linked(bodies)
    g.uniform2i(u('gates'), ...(gates.length ? gates.map((b) => bodies.indexOf(b)) : [-1, -1]))
    const lamps = lighting(this.tables, cam.p, gates)
    g.uniform1i(u('lit'), lamps.length)
    if (lamps.length) {
      g.uniform4fv(
        u('lamps'),
        lamps.flatMap((l) => [...l.p, l.radius]),
      )
      g.uniform3fv(
        u('energy'),
        lamps.flatMap((l) => l.color),
      )
    }
    const focus = env.brush
    g.uniform1i(u('selected'), focus ? bodies.indexOf(focus.b) : -1)
    if (focus) {
      g.uniform3fv(u('inspect'), focus.inspect || [0, 0, 0])
      g.uniform1f(u('magnification'), focus.scale || 1)
      g.uniform4f(u('brushCell'), ...focus.cell, focus.r)
      g.uniform1i(u('square'), focus.square ? 1 : 0)
    }
    this.bloom.begin(w, h)
    g.drawArrays(g.TRIANGLES, 0, 3)
    this.bloom.end()
    g.useProgram(this.program)
  }
}
