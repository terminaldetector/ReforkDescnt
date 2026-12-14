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
    const program = g.createProgram()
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
      if (i) g.texStorage2D(t, 1, g.R16UI, 256, 640)
      else g.texStorage3D(t, 1, g.R8UI, 256, 256, 256)
    }
    g.uniform1i(u('pool'), 0)
    g.uniform1i(u('pages'), 1)
    this.reset()
  }
  reset() {
    this.tables = new Map()
    this.free = Array.from({ length: 4096 }, (_, i) => 4096 - i)
  }
  sync(bodies) {
    const { g, tables, free } = this
    for (const [b, t] of tables)
      if (!bodies.includes(b)) {
        for (const k of t.data) if (k) free.push(k)
        tables.delete(b)
      }
    this.uploads = 0
    g.activeTexture(g.TEXTURE0)
    for (const [i, b] of bodies.entries()) {
      let t = tables.get(b)
      if (!t) {
        t = { data: new Uint16Array(4096) }
        tables.set(b, t)
        for (const k of b.chunks.keys()) b.dirty.add(k)
      }
      let changed = i !== t.i
      for (const k of b.dirty) {
        const c = b.chunks.get(k)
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
            g.UNSIGNED_BYTE,
            c.data,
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
        g.texSubImage2D(g.TEXTURE_2D, 0, 0, i * 16, 256, 16, g.RED_INTEGER, g.UNSIGNED_SHORT, t.data)
        g.activeTexture(g.TEXTURE0)
      }
    }
  }
  draw(bodies, cam, env) {
    const { g, u } = this
    this.sync(bodies)
    const w = g.canvas.width,
      h = g.canvas.height
    g.viewport(0, 0, w, h)
    g.uniform3f(u('lens'), w, h, 2 * Math.tan((cam.fov * Math.PI) / 360))
    g.uniform3fv(u('zenith'), env.up)
    g.uniform3fv(u('sun'), env.sun)
    g.uniform3fv(u('skyColor'), env.sky)
    g.uniform1f(u('air'), env.air)
    g.uniformMatrix3fv(u('view'), false, matrix(cam.q))
    g.uniform1i(u('count'), bodies.length)
    g.uniform4fv(
      u('origin'),
      bodies.flatMap((b) => [...sub(b.p, cam.p), 1 / b.s]),
    )
    g.uniform4fv(
      u('low'),
      bodies.flatMap((b) => [...b.lo, b.flash || 0]),
    )
    g.uniform4fv(
      u('high'),
      bodies.flatMap((b) => [...b.hi, 0]),
    )
    g.uniformMatrix3fv(
      u('local'),
      false,
      bodies.flatMap((b) => matrix(inv(b.q))),
    )
    g.drawArrays(g.TRIANGLES, 0, 3)
  }
}
