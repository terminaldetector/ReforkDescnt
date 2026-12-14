import { Renderer } from '../render/renderer.js'
import { palette, patch } from '../world/grid.js'
import { save, restore } from '../world/save.js'
import { axis, quat, rot, X, Y } from '../world/math.js'
import { dt, fits } from '../sim/physics.js'
import { lab, labCut } from './lab.js'
import { orbit } from './orbit.js'
import { Game } from './game.js'
import { hud } from './hud.js'
import { names } from './models.js'
import { tour } from './tour.js'
const $ = (id) => document.getElementById(id),
  view = $('view'),
  ui = $('hud'),
  menu = $('menu')
const state = { running: false, menu: false, profile: false, nav: true, ms: 0, beacon: -1 }
let scene = 'orbit',
  game,
  renderer,
  auto = null,
  previous,
  started = 0,
  keys = {},
  mouse = 0,
  last = 0,
  acc = 0,
  needsDraw = true,
  dirty = false,
  saveAt = 0,
  audio
let width = 960,
  frames = 0,
  quality = 0
const scenes = { orbit, lab }
function fail(err) {
  $('error').hidden = false
  $('error').textContent = String(err)
  console.error(err)
}
function event(type) {
  if (type === 'change') {
    dirty = true
    saveAt = performance.now() + 800
    return
  }
  if (!audio || audio.state !== 'running') return
  const t = audio.currentTime,
    osc = audio.createOscillator(),
    gain = audio.createGain()
  const freq = { shot: 840, damage: 155, drill: 82, warn: 490, block: 260, death: 240 }[type] || 200
  osc.type = type === 'drill' ? 'sawtooth' : 'triangle'
  osc.frequency.setValueAtTime(freq, t)
  osc.frequency.exponentialRampToValueAtTime(type === 'warn' ? 980 : 45, t + 0.16)
  gain.gain.setValueAtTime(0.085, t)
  gain.gain.exponentialRampToValueAtTime(0.0001, t + 0.22)
  osc.connect(gain)
  gain.connect(audio.destination)
  osc.start(t)
  osc.stop(t + 0.25)
}
function persist() {
  if (auto || !game) return
  try {
    localStorage.setItem('vektor.1.' + scene, save(game.world))
    dirty = false
    $('status').textContent = 'Сохранено • ' + new Date().toLocaleTimeString()
  } catch (e) {
    dirty = true
    saveAt = performance.now() + 12000
    game.message('Ошибка сохранения')
    $('status').textContent = String(e)
  }
}
function openScene(name, reset = false) {
  if (game && !reset) persist()
  scene = name
  state.beacon = -1
  let world
  try {
    const key = 'vektor.1.' + scene
    if (reset) localStorage.removeItem(key)
    const data = localStorage.getItem(key)
    if (data) world = restore(scenes[name], data)
  } catch (e) {
    $('status').textContent = String(e)
  }
  game = new Game(world || scenes[name](), event)
  renderer.reset()
  dirty = false
  needsDraw = true
  updateButtons()
}
function updateButtons() {
  for (const id of ['ai', 'god', 'profile', 'nav', 'lab', 'orbit'])
    $(id).classList.toggle('on', !!(state[id] || game[id] || scene === id))
  $('ai').textContent = game.ai ? 'AI ON' : 'AI OFF'
  $('god').textContent = 'God mode ' + (game.god ? 'ON' : 'OFF')
  $('labTools').hidden = scene !== 'lab'
}
function stopTour() {
  if (!auto) return
  auto = null
  game = previous
  renderer.reset()
  state.running = false
  needsDraw = true
  dirty = false
}
function pane(tab) {
  stopTour()
  state.menu = !!tab
  menu.hidden = !tab
  needsDraw = true
  if (!tab) return
  state.running = false
  keys = {}
  mouse = 0
  if (document.pointerLockElement) document.exitPointerLock()
  for (const id of ['create', 'settings', 'help']) {
    $(id + 'Pane').hidden = tab !== id
    $(id).classList.toggle('on', tab === id)
  }
  updateButtons()
}
function play() {
  pane(null)
  state.running = true
  last = performance.now()
  needsDraw = true
  if (!quality && frames === 0) {
    const gl = renderer.g,
      ext = gl.getExtension('WEBGL_debug_renderer_info')
    if (ext && /swiftshader|llvmpipe/i.test(gl.getParameter(ext.UNMASKED_RENDERER_WEBGL))) {
      width = 320
      resize()
    }
  }
  try {
    ui.requestPointerLock()?.catch(() => {})
  } catch {}
  try {
    audio ??= new AudioContext()
    audio.resume()
  } catch {}
}
function setButtons() {
  for (const id of ['create', 'settings', 'help']) $(id).onclick = () => pane(id)
  for (const id of ['ai', 'god', 'profile', 'nav'])
    $(id).onclick = () => {
      const obj = id === 'ai' || id === 'god' ? game : state
      obj[id] = !obj[id]
      updateButtons()
      needsDraw = true
    }
  for (const id of ['orbit', 'lab'])
    $(id).onclick = () => {
      if (scene !== id) openScene(id)
    }
  $('reset').onclick = () => {
    if (confirm('Удалить правки и объекты текущей сцены?')) {
      openScene(scene, true)
      $('status').textContent = 'Создана чистая сцена'
    }
  }
  $('quality').onchange = () => {
    quality = +$('quality').value
    width = quality || 800
    resize()
  }
  $('cam').onclick = () => {
    game.respawn()
    needsDraw = true
  }
  for (const id of ['before', 'after'])
    $(id).onclick = () => {
      const b = game.bodies[0],
        back = labCut(b, id === 'after')
      game.remember(() => patch(b, back))
      needsDraw = true
    }
  $('replay').onclick = () => {
    persist()
    pane(null)
    previous = game
    game = new Game(orbit(), event)
    auto = tour(game)
    state.running = true
    renderer.reset()
    last = performance.now()
  }
  $('close').onclick = play
  $('save').onclick = persist
  $('undo').onclick = () => {
    game.undo()
    needsDraw = true
  }
  for (const id of [1, 3, 5, 6, 7, 9, 10, 14, 17, 19, 8, 11]) {
    const el = document.createElement('button')
    el.innerHTML = '<i class="swatch" style="background:#' + palette[id][1] + '"></i>' + palette[id][0]
    el.onclick = () => {
      game.material = id
      game.select(2)
      play()
    }
    $('materials').append(el)
  }
  for (const id of ['crate', 'beam', 'core', 'glider', 'gate', 'walker', 'drone']) {
    const el = document.createElement('button')
    el.textContent = names[id]
    el.onclick = () => {
      game.spawn(id)
      play()
    }
    $('objects').append(el)
  }
}
function resize() {
  ui.width = innerWidth
  ui.height = innerHeight
  view.width = Math.min(width, innerWidth)
  view.height = Math.round((view.width * innerHeight) / innerWidth)
  needsDraw = true
}
function input() {
  const k = (key) => Number(!!keys[key])
  return {
    x: k('KeyD') - k('KeyA'),
    z: k('KeyW') - k('KeyS'),
    y: k('Space') - k('KeyC'),
    roll: k('KeyE') - k('KeyQ'),
    boost: k('ShiftLeft') || k('ShiftRight'),
    brake: k('KeyX') * Number($('brake').value),
    level: k('KeyL'),
    fire: !!mouse,
    alt: mouse === 3,
  }
}
function frame(now) {
  const elapsed = Math.max(0, now - last)
  last = now
  if (state.running) {
    state.ms = state.ms * 0.92 + elapsed * 0.08
    acc += Math.min(0.2, elapsed / 1000)
    const control = input()
    while (acc >= dt) {
      if (auto) {
        if (auto.next().done) {
          stopTour()
          acc = 0
          break
        }
      } else game.step(control)
      acc -= dt
    }
    if (++frames % (state.ms > 90 ? 4 : 21) === 0 && !quality) {
      let target =
        state.ms > 49
          ? Math.max(256, Math.floor(width * 0.74))
          : state.ms < 21
            ? Math.min(innerWidth, 1600, width + 80)
            : width
      if (target !== width) {
        width = target
        resize()
      }
    }
    needsDraw = true
  }
  if (needsDraw) {
    renderer.draw(game.bodies, game.cam, game.env)
    hud(ui, game, state)
    needsDraw = false
  }
  if (!auto && ((dirty && now > saveAt) || (state.running && now - started > 12000))) {
    persist()
    started = now
  }
  requestAnimationFrame(frame)
}
function pause() {
  if (auto) stopTour()
  state.running = false
  mouse = 0
  keys = {}
  needsDraw = true
  if (!state.menu) persist()
}
document.addEventListener('pointerlockchange', () => {
  if (!document.pointerLockElement && !auto) pause()
})
window.addEventListener('blur', pause)
window.addEventListener('resize', resize)
window.addEventListener('pagehide', persist)
window.addEventListener('keydown', (e) => {
  const k = e.code
  if (['Tab', 'Space', 'KeyF'].includes(k)) e.preventDefault()
  if (e.repeat) return
  if (k === 'Escape') {
    if (state.menu) pane(null)
    pause()
    return
  }
  if (k === 'Tab' || k === 'KeyH') {
    state.menu ? play() : pane(k === 'Tab' ? 'create' : 'help')
    return
  }
  if (auto) return
  if (k === 'KeyP' || k === 'KeyN') {
    $(k === 'KeyP' ? 'profile' : 'nav').click()
    return
  }
  if (!state.running) return
  keys[k] = true
  if (/^Digit[1-4]$/.test(k)) game.select(Number(k[5]) - 1)
  if (k === 'KeyV' && game.world.nav.length) {
    state.beacon = (state.beacon + 1) % game.world.nav.length
    state.nav = true
    const b = game.bodies.find((b) => b.baseId === game.world.nav[state.beacon])
    game.message('Курс • ' + b.name)
  }
  if (k === 'KeyZ') game.undo()
  if (k === 'KeyK') {
    persist()
    if (!dirty) game.message('Сцена сохранена')
  }
  if (k === 'KeyF') game.board()
  if (k === 'KeyG' || k === 'Delete') game.manipulate(k === 'Delete')
})
window.addEventListener('keyup', (e) => (keys[e.code] = false))
window.addEventListener('mouseup', () => (mouse = 0))
ui.oncontextmenu = (e) => e.preventDefault()
ui.onmousedown = (e) => {
  if (auto) return
  if (!state.running) {
    play()
    return
  }
  if (state.menu) {
    play()
    return
  }
  mouse = e.button + 1
  game.action(mouse === 3)
}
ui.onwheel = (e) => {
  if (game.held) game.hold = Math.max(3, Math.min(16, game.hold + Math.sign(e.deltaY)))
}
window.addEventListener('mousemove', (e) => {
  if (auto || !state.running || game.dead) return
  const x = e.movementX * 0.00235,
    y = e.movementY * 0.00235
  if (keys.KeyR && game.held) {
    const b = game.held
    b.q = quat(axis(rot(game.actor.q, Y), x * 3), quat(axis(rot(game.actor.q, X), y * 3), b.q))
  } else game.look(x, y)
})
try {
  renderer = new Renderer(view)
  setButtons()
  openScene('orbit')
  resize()
  requestAnimationFrame(frame)
} catch (e) {
  fail(e)
}
