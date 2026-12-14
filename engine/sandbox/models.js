import { Body } from '../world/grid.js'
import { I } from '../world/math.js'
export const names = {
  crate: 'Контейнер',
  beam: 'Балка',
  core: 'Реактор',
  glider: 'Глайдер',
  walker: 'Шагоход',
  drone: 'Перехватчик',
  gate: 'Портал',
  debris: 'Обломок',
}
export function model(kind, p, q = I) {
  const b = new Body(kind, p, kind === 'gate' ? 0.25 : 0.2, q)
  b.name = names[kind]
  const box = (...a) => b.box(...a)
  if (kind === 'crate') {
    box(-4, -4, -4, 4, 4, 4, 9)
    for (const x of [-4, 3])
      for (const y of [-4, 3]) {
        box(x, y, -4, x + 1, y + 1, 4, 8)
        box(-4, x, y, 4, x + 1, y + 1, 8)
        box(x, -4, y, x + 1, 4, y + 1, 8)
      }
    box(-2, -2, -5, 2, 2, 5, 6)
    box(-1, 0, -5, 1, 1, 5, 10)
  } else if (kind === 'beam') {
    box(-12, -1, -1, 12, 1, 1, 6)
    for (const y of [-2, 1]) box(-12, y, -2, 12, y + 1, 2, 17)
  } else if (kind === 'core') {
    for (let i = -5; i < 5; i++)
      for (let j = -5; j < 5; j++)
        for (let k = -5; k < 5; k++)
          if (Math.hypot(i + 0.5, j + 0.5, k + 0.5) < 5)
            b.set(i, j, k, i === 0 || j === 0 || k === 0 ? 10 : 19)
  } else if (kind === 'glider') {
    box(-2, -2, -6, 2, 2, 6, 7)
    box(-2, 1, -4, 2, 3, 2, 8)
    box(-1, 2, -3, 1, 3, 1, 14)
    for (let i = 0; i < 8; i++) {
      box(-i - 1, -1, i - 5, i + 1, 1, 4, i > 5 ? 9 : 7)
    }
    for (const x of [-6, 4]) {
      box(x, -1, 0, x + 2, 2, 6, 8)
      box(x, 0, 6, x + 2, 1, 7, 10)
      box(x, 1, 3, x + 1, 4, 5, 9)
    }
    box(-1, -1, -7, 1, 1, -5, 9)
  } else if (kind === 'walker') {
    b.mob = true
    b.hp = 90
    for (const x of [-4, 2])
      for (const z of [-3, 1]) {
        box(x, -5, z, x + 2, 0, z + 2, 8)
        box(x, -4, z, x + 2, -2, z + 2, 17)
      }
    box(-4, -1, -3, 4, 3, 3, 5)
    box(-3, 1, -4, 3, 4, 1, 15)
    box(-2, 2, -4, 2, 3, -3, 16)
  } else if (kind === 'drone') {
    b.mob = true
    b.hp = 80
    box(-3, -2, -3, 3, 2, 3, 15)
    box(-2, -1, -4, 2, 1, -3, 16)
    for (let i = -7; i < 7; i++) {
      const j = Math.floor(Math.abs(i + 0.5) / 2)
      box(i, j - 1, j - 2, i + 1, j + 1, j + 2, 5)
      box(i, -j - 1, j - 1, i + 1, -j + 1, j + 2, 8)
      if (Math.abs(i + 0.5) > 5) b.set(i, j, j - 3, 16)
    }
  } else if (kind === 'gate') {
    b.frozen = true
    for (let i = -11; i < 11; i++)
      for (let j = -11; j < 11; j++) {
        let l = Math.hypot(i + 0.5, j + 0.5)
        if (l < 11 && l > 9) box(i, j, -1, i + 1, j + 1, 1, l < 10 ? 10 : 8)
      }
  }
  return b
}
