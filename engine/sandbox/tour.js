import { dt } from '../sim/physics.js'
import { idle } from './game.js'
import { O, F, X, Y, unit, len, sub, mul, add, quat, rot, align, inv, clamp, dot } from '../world/math.js'
import { cast } from '../world/grid.js'
// Deterministic autopilot. Only issues normal flight, tool and spawn commands.
export function* tour(g) {
  const moon = g.bodies[1],
    rock = g.bodies[2]
  const bore = [190.32, 216.28, -260]
  const mark = (p) => len(sub(g.actor.p, p))
  const log = (s) => {
    g.caption = s
    console.log(
      g.time.toFixed(2),
      s,
      g.actor.p.map((x) => +x.toFixed(2)),
      g.hp,
    )
  }
  function aim(d) {
    const front = g.front
    g.actor.q = quat(
      align(front, d, Math.min(0.11, 0.031 / (Math.acos(clamp(dot(front, d), -1, 1)) || 1))),
      g.actor.q,
    )
  }
  function* fly(p, lookAt, seconds = 35) {
    for (let i = 0; i < seconds / dt; i++) {
      const delta = sub(p, g.actor.p),
        r = len(delta)
      const desired = mul(unit(delta), Math.min(23.8, Math.sqrt(33 * r), r * 2))
      const acc = sub(desired, g.actor.v)
      aim(unit(sub(lookAt || p, g.actor.p)))
      const [x, y, z] = rot(inv(g.actor.q), acc)
      g.step(len(acc) > 0.18 ? { x, y, z: -z, roll: 0, boost: true, brake: 0 } : idle)
      yield
      if (r < 0.32 && len(g.actor.v) < 0.65) return
    }
    throw Error('Маршрут заблокирован ' + JSON.stringify([p, g.actor.p]))
  }
  function* hold(seconds, dir = F) {
    for (let i = 0; i < seconds / dt; i++) {
      aim(typeof dir === 'function' ? dir() : dir)
      g.step({ ...idle, brake: 12 })
      yield
    }
  }
  log('01   Старт • Кальдера')
  yield* hold(1.3, unit([0, 0.09, -1]))
  log('02   Форсаж • курс на Луну')
  yield* fly([10, 218, -337], [10, 218, -390])
  log('03   Луна • крен на 90°')
  function* roll(sign) {
    for (let i = 0; i < 60; i++) {
      aim(F)
      g.step({ ...idle, brake: 12, roll: sign })
      yield
    }
  }
  yield* hold(0.45)
  yield* roll(1)
  yield* fly([10, 218, -361], [10, 218, -398], 6)
  log('03   Выработка • задний ход')
  yield* hold(0.48)
  yield* fly([10, 218, -334], [10, 218, -398], 6)
  yield* roll(-1)
  log('04   Пояс • курс на Ядро')
  yield* fly(bore, rock.p)
  yield* hold(1)
  g.select(1)
  if (!cast(rock, g.cam.p, F, 38)) throw Error('Missing rock')
  log('05   Бур • сквозной проход')
  for (let i = 0; i < 900 && cast(rock, g.cam.p, F, 38); i++) {
    aim(F)
    g.step({ ...idle, brake: 12, fire: i % 38 === 0 })
    yield
  }
  if (cast(rock, g.cam.p, F, 38)) throw Error('Drill failed')
  log('06   Вход в астероид')
  yield* fly([190.32, 216.28, -283], [190.32, 216.28, -321])
  yield* hold(0.7)
  log('07   Спавн • перехватчик')
  g.select(0)
  const drone = g.spawn('drone')
  if (!drone) throw Error('Spawn failed')
  const track = () => unit(sub(drone.p, g.actor.p))
  yield* hold(0.82, track)
  log('08   Бой • God mode выключен')
  g.action()
  yield* hold(0.67, track)
  g.action()
  for (let i = 0; i < 1500 && !g.dead; i++) {
    aim(track())
    g.step({ ...idle, brake: 12 })
    yield
  }
  if (!g.dead) throw Error('No death')
  log('09   Глайдер потерян')
  while (g.dead) {
    g.step()
    yield
  }
  log('10   Возрождение • Кальдера')
  yield* hold(1.2, unit([0, 0.12, -1]))
  log('11   Возврат к астероиду')
  yield* fly(bore, rock.p)
  yield* hold(0.85)
  if (cast(rock, g.cam.p, F, 38) || !g.bodies.includes(drone) || g.deaths !== 1)
    throw Error('Persistence failed')
  log('12   Пролом и перехватчик сохранились')
  yield* hold(1.6)
}
