import { F, rot, inv, len, sub, mul, add, clamp } from '../world/math.js'
import { toolsList } from './game.js'
import { palette, ray } from '../world/grid.js'
const mint = '#7fffe4',
  white = '#f6fafb',
  muted = '#adbed0',
  amber = '#ffb060',
  dark = 'rgba(6,15,32,.81)',
  red = '#ff5261'
export function hud(canvas, g, state) {
  const c = canvas.getContext('2d'),
    scale = Math.min(canvas.width / 1100, canvas.height / 625)
  const W = canvas.width / scale,
    H = canvas.height / scale,
    x = W / 2,
    y = H / 2
  c.setTransform(scale, 0, 0, scale, 0, 0)
  c.clearRect(0, 0, W, H)
  function text(t, x, y, size = 13, color = white, align = 'left', bold = 600, font = 'Arial, sans-serif') {
    c.font = bold + ' ' + size + 'px ' + font
    c.textAlign = align
    c.fillStyle = color
    c.fillText(t, x, y)
  }
  const mono = (t, x, y, s = 13, color = white, align = 'left') =>
    text(t, x, y, s, color, align, 600, 'monospace')
  function rect(x, y, w, h, color) {
    c.fillStyle = color
    c.fillRect(x, y, w, h)
  }
  function line(a, b, color, w = 1) {
    c.beginPath()
    c.moveTo(...a)
    c.lineTo(...b)
    c.strokeStyle = color
    c.lineWidth = w
    c.stroke()
  }
  function path(pts, color, w = 1.6) {
    c.strokeStyle = color
    c.lineWidth = w
    c.beginPath()
    for (const p of pts) c.lineTo(...p)
    c.stroke()
  }
  function panel(x, y, w, h, color = dark) {
    c.fillStyle = color
    c.beginPath()
    c.moveTo(x, y)
    c.lineTo(x + w, y)
    c.lineTo(x + w, y + h - 9)
    c.lineTo(x + w - 9, y + h)
    c.lineTo(x, y + h)
    c.fill()
  }
  const cam = g.cam,
    eye = cam.p,
    focus = y / Math.tan((cam.fov * Math.PI) / 360)
  function project(p) {
    let [u, v, w] = rot(inv(cam.q), sub(p, eye))
    if (w > -0.04) return null
    return [x - (u * focus) / w, y + (v * focus) / w, -w]
  }
  if (state.clean) return
  if (g.hit > 0) {
    const grad = c.createRadialGradient(x, y, H * 0.22, x, y, W * 0.57)
    grad.addColorStop(0, 'rgba(250,18,40,0)')
    grad.addColorStop(1, 'rgba(250,18,40,' + g.hit + ')')
    rect(0, 0, W, H, grad)
  }
  for (const e of g.effects) {
    const a = project(e.p)
    if (!a) continue
    if (e.end) {
      const b = project(e.end) || [x, y]
      line(a, b, e.color + '48', 10)
      line(a, b, e.color, 3)
      line(a, b, white, 1)
    } else {
      const r = clamp((20 * e.life) / a[2], 1.4, 6)
      rect(a[0], a[1], r, r, e.color)
    }
  }
  const { body, g: accel } = g.env
  if (state.nav && g.zoom === 1)
    for (const id of g.world.nav) {
      const b = g.bodies.find((a) => a.baseId === id)
      const dist = len(sub(b.p, eye)),
        p = project(b.p)
      if (
        !g.caption &&
        id === g.world.nav[state.beacon] &&
        (!p || p[0] < 32 || p[1] < 72 || p[0] > W - 32 || p[1] > H - 90)
      ) {
        const [dx, dy] = rot(inv(cam.q), sub(b.p, eye)),
          angle = Math.atan2(-dy, dx)
        const u = x + Math.cos(angle) * H * 0.34,
          v = y + Math.sin(angle) * H * 0.34
        c.save()
        c.translate(u, v)
        c.rotate(angle)
        path(
          [
            [-7, -8],
            [3, 0],
            [-7, 8],
          ],
          dark,
          6,
        )
        path(
          [
            [-7, -8],
            [3, 0],
            [-7, 8],
          ],
          mint,
          3,
        )
        c.restore()
        const tx = u - 71 * Math.cos(angle),
          ty = v - 19 * Math.sin(angle)
        panel(tx - 56, ty - 12, 112, 23)
        mono(b.name.toUpperCase(), tx, ty + 4, 11, mint, 'center')
      }
      if (!p || dist < b.radius * 1.12) continue
      const [u, v, z] = p
      if (u < 30 || v < 72 || u > W - 30 || v > H - 85) continue
      const r = clamp((b.radius * focus) / z, 12, 100)
      const label = b.name.toUpperCase() + '  ' + Math.round(dist - b.radius) + ' м'
      const dx = u > x + W * 0.24 ? -1 : 1,
        tx = u + dx * (r * 0.69 + 18),
        ty = v - r * 0.68 - 16
      path(
        [
          [u + dx * r * 0.52, v - r * 0.5],
          [tx, ty],
          [tx + dx * 16, ty],
        ],
        white,
        1,
      )
      rect(tx + (dx < 0 ? -132 : 0), ty - 21, 132, 21, '#08132aaa')
      mono(label, tx + dx * 6, ty - 6, 12, mint, dx < 0 ? 'right' : 'left')
    }
  for (const b of g.bodies)
    if (b.mob || b === g.held) {
      const p = project(b.p)
      if (!p) continue
      const [u, v, z] = p,
        k = clamp((focus * 1.6) / z, 18, 180),
        col = b === g.held ? mint : red
      if (ray(g.bodies, eye, mul(sub(b.p, eye), 1 / len(sub(b.p, eye))), len(sub(b.p, eye)) - 0.2, b))
        continue
      for (const s of [-1, 1])
        path(
          [
            [u + k * s, v - 10],
            [u + (k + 5) * s, v],
            [u + k * s, v + 10],
          ],
          col,
          2,
        )
      panel(u - 64, v - k - 25, 128, 22, dark)
      text(
        b.charge > 0 ? '!   АТАКА' : b.name.toUpperCase(),
        u,
        v - k - 10,
        11,
        b.charge > 0 ? red : white,
        'center',
      )
      rect(u - 45, v - k, (90 * b.hp) / (b.kind === 'drone' ? 80 : b.kind === 'walker' ? 90 : 100), 3, col)
    }
  // Reticle
  for (let r = 0; r < 4; r++) {
    c.save()
    c.translate(x, y)
    c.rotate((Math.PI * r) / 2)
    line([8, 0], [16, 0], dark, 4)
    line([8, 0], [16, 0], mint, 1.8)
    c.restore()
  }
  rect(x - 2, y - 2, 4, 4, white)
  panel(22, 21, 234, 61)
  for (let i = 0; i < 3; i++)
    path(
      [
        [34 + i * 7, 56],
        [43 + i * 7, 37],
        [50 + i * 7, 56],
      ],
      i === 0 ? mint : white,
      2.4,
    )
  text('V E K T O R', 78, 46, 16)
  mono(
    (body?.name || 'Свободный полёт').toUpperCase() + '  /  ' + accel.toFixed(1) + ' м/с²',
    78,
    67,
    12,
    mint,
  )
  if (state.profile) {
    panel(22, 87, 234, 27)
    mono(
      (state.ms || 0).toFixed(1) +
        ' мс   ' +
        g.bodies.reduce((n, b) => n + b.chunks.size, 0) +
        ' чанк.   ' +
        g.bodies.filter((b) => !b.frozen && !b.sleep && (!b.fixed || len(b.w))).length +
        '/' +
        g.bodies.length +
        ' тел',
      33,
      105,
      12,
      muted,
    )
  }
  if (g.tool === 2) {
    const h = g.target(38),
      step = h ? h.b.s / (1 << g.depth) : null
    const size =
      step == null
        ? '—'
        : step < 0.001
          ? (step * 1e6).toFixed(1) + ' мкм'
          : step < 0.1
            ? (step * 1e3).toFixed(2) + ' мм'
            : step.toFixed(3) + ' м'
    panel(x - 205, 75, 410, 32)
    mono(
      (g.depth === 12 ? 'ЭКСТРИМ' : 'L' + g.depth) +
        '   ×' +
        (1 << g.depth) +
        '   /   ' +
        size +
        '   /   M  ' +
        (g.zoom > 1 ? '×' + Math.round(g.zoom) : 'ЛУПА'),
      x,
      96,
      14,
      mint,
      'center',
    )
  }
  if (g.god || !g.ai) mono([g.god ? 'GOD' : '', !g.ai ? 'AI OFF' : ''].join(' '), 32, 136, 14, amber)
  if (!g.caption && g.world.site) {
    panel(x - 117, 21, 234, 39)
    mono('ВЕРФЬ   /   ' + g.world.seed, x, 46, 13, mint, 'center')
  }
  if (g.caption) {
    panel(x - 192, 24, 384, 39)
    text(g.caption, x, 49, 15, mint, 'center')
  } else {
    panel(W - 244, 21, 222, 39)
    mono('TAB', W - 230, 46, 14, mint)
    text('СОЗДАТЬ', W - 195, 46, 12)
    mono('H', W - 113, 46, 14, mint)
    text('КЛАВИШИ', W - 95, 46, 12)
  }
  if (g.time < g.until) {
    panel(x - 158, H - 156, 316, 32)
    text(g.notice, x, H - 135, 14, white, 'center')
  }
  const by = H - 91
  panel(22, by, 195, 66)
  text('ЗДОРОВЬЕ', 37, by + 26, 12, muted)
  mono(g.hp, 200, by + 28, 22, g.hp <= 30 ? red : white, 'right')
  for (let i = 0; i < 20; i++)
    rect(37 + i * 8.15, by + 41, 6.1, 10, i * 5 < g.hp ? (g.hp <= 30 ? red : mint) : '#384358')
  panel(W - 217, by, 195, 66)
  text(g.actor.walk ? 'ПЕШКОМ' : 'ГЛАЙДЕР', W - 201, by + 26, 12, muted)
  mono(len(g.actor.v).toFixed(1) + ' м/с', W - 39, by + 28, 17, white, 'right')
  rect(W - 201, by + 43, 160, 6, '#384358')
  rect(W - 201, by + 43, 160 * Math.min(1, len(g.actor.v) / 24), 6, amber)
  for (let i = 0; i < 6; i++) {
    const u = x - 312 + i * 105,
      col = g.tool === i ? mint : muted
    panel(u, by, 100, 66, g.tool === i ? 'rgba(9,43,53,.94)' : dark)
    if (g.tool === i) rect(u, by, 100, 3, mint)
    mono(i + 1, u + 9, by + 19, 11, col)
    text(toolsList[i], u + 50, by + 55, 13, col, 'center')
    c.save()
    c.translate(u + 50, by + 23)
    if (i === 0) {
      path(
        [
          [-16, 6],
          [-4, -3],
          [-1, 0],
          [12, -9],
          [4, 2],
          [0, 2],
          [-7, 8],
          [-4, 3],
          [-16, 6],
        ],
        col,
        2,
      )
      line([-15, 0], [-7, -6], col)
    }
    if (i === 1) {
      path(
        [
          [-12, -7],
          [12, -7],
          [0, 10],
          [-12, -7],
        ],
        col,
      )
      for (let j = 0; j < 3; j++) line([-10 + j * 3, -1 + j * 4], [10 - j * 3, -5 + j * 4], col, 2)
    }
    if (i === 2) {
      path(
        [
          [-10, -5],
          [0, -10],
          [10, -5],
          [10, 6],
          [0, 11],
          [-10, 6],
          [-10, -5],
          [0, 0],
          [10, -5],
        ],
        col,
      )
      line([0, 0], [0, 11], col)
      rect(19, -4, 9, 9, '#' + palette[g.material][1])
    }
    if (i === 4) {
      for (const m of [-1, 1])
        path(
          [
            [-14, m * 8],
            [-4, m * 3],
            [14, m * 1],
          ],
          g.tool === 4 ? '#ffe989' : col,
          2,
        )
      line([-14, 0], [14, 0], col)
    }
    if (i === 5) {
      c.strokeStyle = g.tool === 5 ? '#ff8eaf' : col
      c.beginPath()
      c.arc(0, 0, 10, 0, Math.PI * 2)
      c.stroke()
      rect(-3, -3, 6, 6, '#ff568b')
    }
    if (i === 3) {
      for (let j of [-1, 1])
        path(
          [
            [j * 6, -9],
            [j * 13, -4],
            [j * 13, 5],
            [j * 6, 10],
          ],
          col,
          2,
        )
      rect(-4, -4, 8, 8, col)
    }
    c.restore()
  }
  if (!g.caption && !state.menu) {
    const hint = state.running
      ? g.held
        ? 'R + мышь  Поворот     G  Заморозить     ЛКМ  Отпустить'
        : g.tool === 2
          ? (g.shape === 'sphere' ? 'Сфера' : 'Куб') +
            ' ' +
            (2 * g.size + 1) +
            '   /   ' +
            palette[g.material][0] +
            '   •   ПКМ  ' +
            (g.paint ? 'Красить' : 'Ставить') +
            '    B / T'
          : g.tool === 3
            ? 'ЛКМ  Захват     G  Заморозить     Del  Удалить'
            : 'WASD  Тяга     Пробел  Вверх     Shift  Форсаж     X  Тормоз'
      : 'ЩЁЛКНИТЕ ДЛЯ ПОЛЁТА    /    TAB  МЕНЮ'
    panel(x - 216, H - 132, 432, 30)
    text(hint, x, H - 112, 13, white, 'center')
  }
  if (g.dead) {
    rect(0, 0, W, H, 'rgba(46,8,22,.58)')
    text('СВЯЗЬ ПОТЕРЯНА', x, y - 8, 34, white, 'center')
    mono('ВОЗРОЖДЕНИЕ   ' + g.dead.toFixed(1) + ' с', x, y + 31, 17, amber, 'center')
  }
}
