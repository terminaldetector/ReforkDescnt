import { idle } from './game.js'
import { dt } from '../sim/physics.js'
import { len, sub, axis, quat, Y } from '../world/math.js'
// A second reproducible flight in the play world. Each yield is a physics tick.
export function* trial(g) {
  function* run(seconds, controls = {}) {
    for (let i = 0; i < Math.round(seconds / dt); i++) {
      g.step({ ...idle, ...controls })
      yield
    }
  }
  function mark(s) {
    g.caption = s
    console.log(
      g.time.toFixed(2),
      s,
      g.actor.p.map((a) => a.toFixed(1)),
    )
  }
  mark('01   Верфь • сквозной вид')
  yield* run(1.3)
  const hit = g.target()
  if (hit?.b.kind !== 'vault' || hit.segments.length !== 2) throw Error('Нет линии через портал')
  mark('02   Нова • выстрел сквозь портал')
  g.select(5)
  g.action()
  yield* run(1.6)
  if (g.target()?.point[0] < 90) throw Error('Переборка не разрушена')
  mark('03   Контейнер • перенос импульса')
  const box = g.spawn('crate')
  g.select(3)
  g.action()
  yield* run(0.55, { turn: [0, 1, 0] })
  g.action(true)
  yield* run(1.42)
  if (box.transits !== 1) throw Error('Груз не пересёк шлюз')
  if (g.target()?.b === box) g.manipulate(true)
  mark('04   Переход • поворот на 90°')
  yield* run(2.84, { z: 1 })
  yield* run(0.6, { brake: 10 })
  if (!g.actor.transits || g.actor.p[0] < 81.8) throw Error('Глайдер не прошёл')
  mark('05   Резак • точечный вырез')
  g.select(4)
  g.look(0.2, 0)
  g.action()
  yield* run(0.6)
  g.look(-0.2, 0)
  mark('06   Нова • разрушение переборки')
  g.select(5)
  g.action()
  yield* run(1.15)
  mark('07   Выход из отсека')
  yield* run(2.5, { z: 1, roll: 0.15 })
  mark('08   Верфь • внешний корпус')
  for (let i = 0; i < 196; i++) {
    g.actor.q = quat(axis(Y, Math.PI / 196), g.actor.q)
    g.step({ ...idle, roll: -0.15 })
    yield
  }
  yield* run(0.6, { brake: 10 })
}

// An isolated replay uses the same brush, camera and clock as the player.
export function* microscope(g) {
  function* hold(seconds, label) {
    g.caption = label
    for (let i = 0; i < Math.round(seconds / dt); i++) {
      g.step(idle)
      yield
    }
  }
  function edit(radius, paint = 0, shape = 'sphere') {
    g.size = radius
    g.paint = !!paint
    g.material = paint || 19
    g.shape = shape
    g.action(!!paint)
    g.size = 0
  }
  yield* hold(1.2, '01   Переборка за порталом')
  g.setDepth(4)
  g.magnify()
  edit(8, 6, 'box')
  yield* hold(0.8, '02   Сталь • шаг 1 см')
  edit(6, 19)
  yield* hold(0.9, '03   Малахит • шаг 1 см')
  g.setDepth(8)
  edit(8, 17, 'box')
  yield* hold(0.8, '04   Золото • шаг 0,625 мм')
  edit(7, 11)
  yield* hold(0.9, '05   Лава • шаг 0,625 мм')
  g.setDepth(12)
  edit(8, 6, 'box')
  yield* hold(0.9, '06   Экстрим • 17 × 17 ячеек')
  edit(7, 17)
  yield* hold(0.7, '07   Золотой контур')
  edit(6)
  yield* hold(0.7, '08   Первый вырез')
  edit(5, 19)
  yield* hold(0.7, '09   Покраска выреза')
  edit(4)
  yield* hold(0.7, '10   Второй вырез')
  edit(3, 10)
  yield* hold(0.7, '11   Ионная вставка')
  edit(1)
  yield* hold(2.2, '12   Глубина выреза • 0,547 мм')
  g.undo()
  yield* hold(1, '13   Отмена последней правки')
  for (const d of [8, 4, 0]) {
    g.setDepth(d)
    if (!d) g.magnify()
    yield* hold(0.85, '14   Обратный масштаб')
  }
}
