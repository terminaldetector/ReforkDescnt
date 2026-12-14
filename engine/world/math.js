export const X = [1, 0, 0],
  Y = [0, 1, 0],
  Z = [0, 0, 1],
  F = [0, 0, -1],
  I = [0, 0, 0, 1],
  O = [0, 0, 0]
export const add = (a, b) => [a[0] + b[0], a[1] + b[1], a[2] + b[2]],
  sub = (a, b) => [a[0] - b[0], a[1] - b[1], a[2] - b[2]],
  mul = (a, s) => [a[0] * s, a[1] * s, a[2] * s]
export const dot = (a, b) => a[0] * b[0] + a[1] * b[1] + a[2] * b[2],
  cross = (a, b) => [a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]]
export const len = (a) => Math.sqrt(dot(a, a)),
  unit = (a) => mul(a, 1 / (len(a) || 1)),
  clamp = (n, a, b) => Math.max(a, Math.min(n, b)),
  mix = (a, b, t) => add(a, mul(sub(b, a), t))
export const inv = (q) => [-q[0], -q[1], -q[2], q[3]],
  rot = (q, a) => add(a, mul(cross(q, add(cross(q, a), mul(a, q[3]))), 2))
export function quat(a, b) {
  const c = add(add(mul(a, b[3]), mul(b, a[3])), cross(a, b))
  c.push(a[3] * b[3] - dot(a, b))
  const s = Math.hypot(...c)
  return c.map((x) => x / s)
}
export const axis = (u, t) => [...mul(unit(u), Math.sin(t / 2)), Math.cos(t / 2)]
export function align(a, b, k = 1) {
  const n = cross(a, b)
  return axis(
    len(n) > 1e-6 ? n : Math.abs(a[0]) < 0.9 ? cross(a, X) : cross(a, Y),
    Math.acos(clamp(dot(a, b), -1, 1)) * k,
  )
}
export const look = (d) =>
  quat(axis(Y, Math.atan2(-d[0], -d[2])), axis(X, Math.asin(clamp(unit(d)[1], -1, 1))))
export function noise(x, y, z, seed = 0) {
  let a = Math.imul(x, 11953) ^ Math.imul(y, 337541) ^ Math.imul(z, 991) ^ seed
  a = Math.imul(a ^ (a >>> 13), 0x45d9f3b)
  return ((a ^ (a >>> 16)) >>> 0) / 4294967296
}
