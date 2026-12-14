import { trial, microscope } from './trial.js'
import { foundry } from './foundry.js'
import { decodeModel, encodeVox } from '../bridge/formats.js'
import { skin } from '../sim/physics.js'
import { add, mul, sub, len } from '../world/math.js'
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
let lastWorld, lastWidth, lastHeight, lastRevision
let width = 960,
  frames = 0,
  quality = 0
const scenes = { orbit, lab, foundry }
function fail(err) {
  $('error').hidden = false
  $('error').textContent = String(err)
  console.error(err)
}
function event(type) {
  if (type === 'change') {
    if (game) game.drawVersion = (game.drawVersion || 0) + 1
    dirty = true
    saveAt = performance.now() + 800
    return
  }
  if (!audio || audio.state !== 'running') return
  const t = audio.currentTime,
    osc = audio.createOscillator(),
    gain = audio.createGain()
  const freq =
    {
      slice: 1160,
      nova: 380,
      boom: 85,
      shot: 840,
      damage: 155,
      drill: 82,
      warn: 490,
      block: 260,
      death: 240,
    }[type] || 200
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
function openScene(name, reset = false, seed) {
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
  game = new Game(world || scenes[name](seed), event)
  $('seed').value = game.world.seed
  $('seedRow').hidden = scene === 'lab'
  if (reset) persist()
  renderer.reset()
  dirty = false
  needsDraw = true
  updateButtons()
}
function updateButtons() {
  for (const id of ['ai', 'god', 'profile', 'nav', 'lab', 'orbit', 'foundry'])
    $(id).classList.toggle('on', !!(state[id] || game[id] || scene === id))
  $('ai').textContent = game.ai ? 'AI ON' : 'AI OFF'
  $('god').textContent = 'God mode ' + (game.god ? 'ON' : 'OFF')
  $('paint').classList.toggle('on', game.paint)
  $('paint').textContent = game.paint ? 'Покраска' : 'Постройка'
  $('form').value = game.shape
  $('depth').value = game.depth
  $('brush').value = game.size
  $('diameter').textContent = 1 + 2 * game.size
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
  if (state.running && !auto) persist()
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
  $('random').onclick = () => {
    $('seed').value = crypto.getRandomValues(new Uint32Array(1))[0]
  }
  $('generate').onclick = () => {
    const value = $('seed').value,
      seed = Number(value)
    if (!value || !Number.isInteger(seed) || seed < 0 || seed > 4294967295) {
      $('status').textContent = 'Введите целое число от 0 до 4294967295'
      return
    }
    if (confirm('Заменить текущую сцену новым миром? Правки в этом слоте будут сброшены.'))
      openScene(scene, true, seed)
  }
  $('export').onclick = () => {
    const obj = game.held || game.target(180)?.b
    if (!obj) {
      $('status').textContent = 'Наведите прицел на объект'
      return
    }
    const file = new Blob([encodeVox(obj)], { type: 'application/octet-stream' })
    const url = URL.createObjectURL(file),
      link = document.createElement('a')
    link.href = url
    link.download = 'Vektor-' + obj.kind + '.vox'
    link.click()
    setTimeout(() => URL.revokeObjectURL(url), 2000)
    $('status').textContent = 'Экспорт • ' + obj.name
    game.message('Экспорт • ' + obj.name)
  }
  $('openFile').onclick = () => $('file').click()
  $('file').onchange = async () => {
    const file = $('file').files[0]
    if (!file) return
    const active = game
    try {
      const b = await decodeModel(file, +$('scale').value)
      if (active !== game || !state.menu) return
      if (b.revision > 50000) throw Error('Для интерактивного объекта нужно до 50000 вокселей')
      const r = skin(b).radius
      b.q = game.cam.q
      let placed = false
      for (let i = 0; i < 10; i++) {
        b.p = add(game.cam.p, mul(game.front, r + 4 + i * 1.25))
        if (fits(game.bodies, b)) {
          placed = true
          break
        }
      }
      if (!placed) throw Error('Недостаточно места. Выберите открытый участок')
      if (!game.insert(b)) throw Error('Не хватает места в атласе')
      game.message('Импорт • ' + b.revision + ' ячеек • G разморозить')
      needsDraw = true
      $('status').textContent = game.notice
      persist()
      if (!dirty) $('status').textContent = game.notice
    } catch (e) {
      $('status').textContent = e.message
    }
    $('file').value = ''
  }
  $('depth').onchange = () => {
    game.setDepth(+$('depth').value)
    lastWorld = null
    needsDraw = true
  }
  $('magnify').onclick = () => {
    game.magnify()
    play()
  }
  $('form').onchange = () => {
    game.shape = $('form').value
    game.select(2)
    lastWorld = null
    needsDraw = true
  }
  $('brush').oninput = () => {
    game.size = +$('brush').value
    game.select(2)
    lastWorld = null
    $('diameter').textContent = 1 + 2 * game.size
    needsDraw = true
  }
  $('paint').onclick = () => {
    game.paint = !game.paint
    game.select(2)
    updateButtons()
    needsDraw = true
  }
  $('arsenal').onclick = () => {
    game.select(4)
    play()
  }
  $('orb').onclick = () => {
    game.select(5)
    play()
  }
  for (const id of ['create', 'settings', 'help']) $(id).onclick = () => pane(id)
  for (const id of ['ai', 'god', 'profile', 'nav'])
    $(id).onclick = () => {
      const obj = id === 'ai' || id === 'god' ? game : state
      obj[id] = !obj[id]
      updateButtons()
      needsDraw = true
    }
  for (const id of ['orbit', 'lab', 'foundry'])
    $(id).onclick = () => {
      if (scene !== id) openScene(id)
    }
  $('reset').onclick = () => {
    if (confirm('Удалить правки и объекты текущей сцены?')) {
      openScene(scene, true, game.world.seed)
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
    lastWorld = null
    needsDraw = true
  }
  for (const id of ['before', 'after'])
    $(id).onclick = () => {
      const b = game.bodies[0],
        back = labCut(b, id === 'after')
      game.remember(() => patch(b, back))
      needsDraw = true
    }
  $('replay').onclick = () => repeat(false)
  $('trial').onclick = () => repeat(true)
  $('micro').onclick = () => repeat(true, microscope)
  function repeat(dock, sequence = dock ? trial : tour) {
    persist()
    pane(null)
    previous = game
    game = new Game(dock ? foundry() : orbit(), event)
    auto = sequence(game)
    state.running = true
    if (!quality && !frames) {
      const gl = renderer.g,
        ext = gl.getExtension('WEBGL_debug_renderer_info')
      if (ext && /swiftshader|llvmpipe/i.test(gl.getParameter(ext.UNMASKED_RENDERER_WEBGL))) {
        width = 320
        resize()
      }
    }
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
  for (const id of ['crate', 'beam', 'core', 'glider', 'gate', 'gravity', 'walker', 'drone']) {
    const el = document.createElement('button')
    el.textContent = id === 'gravity' ? 'Гравиплита' : names[id]
    el.onclick = () => {
      game.spawn(id)
      play()
    }
    $('objects').append(el)
  }
}
function resize() {
  lastWorld = null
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
    // Menus and toggle changes must not retrace an unchanged paused frame.
    if (
      state.running ||
      game !== lastWorld ||
      view.width !== lastWidth ||
      view.height !== lastHeight ||
      game.drawVersion !== lastRevision ||
      !state.menu
    ) {
      renderer.draw(game.bodies, game.cam, game.presentation)
      lastWidth = view.width
      lastHeight = view.height
      lastWorld = game
      lastRevision = game.drawVersion
    }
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
  const active = state.running
  if (auto) stopTour()
  state.running = false
  state.clean = false
  mouse = 0
  keys = {}
  needsDraw = true
  if (!state.menu && (active || dirty)) persist()
}
document.addEventListener('pointerlockchange', () => {
  if (!document.pointerLockElement && !auto) pause()
})
window.addEventListener('blur', pause)
window.addEventListener('resize', resize)
window.addEventListener('pagehide', () => {
  if (dirty || state.running) persist()
})
window.addEventListener('keydown', (e) => {
  const k = e.code
  if (['Tab', 'Space', 'KeyF'].includes(k)) e.preventDefault()
  if (e.repeat) return
  if (e.target.tagName === 'INPUT' && k !== 'Escape' && k !== 'Tab') return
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
  if (/^Digit[1-6]$/.test(k)) game.select(Number(k[5]) - 1)
  if (k === 'KeyM') game.magnify()
  if (k === 'BracketLeft' || k === 'BracketRight') game.setDepth(game.depth + (k === 'BracketLeft' ? -1 : 1))
  if (k === 'KeyV' && game.world.nav.length) {
    state.beacon = (state.beacon + 1) % game.world.nav.length
    state.nav = true
    const b = game.bodies.find((b) => b.baseId === game.world.nav[state.beacon])
    game.message('Курс • ' + b.name)
  }
  if (k === 'KeyB') {
    game.shape = game.shape === 'sphere' ? 'box' : 'sphere'
    game.select(2)
  }
  if (k === 'KeyT') {
    game.paint = !game.paint
    game.select(2)
  }
  if (k === 'KeyJ') {
    state.clean = !state.clean
    needsDraw = true
  }
  if (k === 'KeyO') $('export').click()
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
  if (e.shiftKey && game.tool === 2) {
    game.setDepth(game.depth - Math.sign(e.deltaY))
    return
  }
  if (game.tool === 2) game.size = Math.max(0, Math.min(8, game.size - Math.sign(e.deltaY)))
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
  openScene('foundry')
  resize()
  requestAnimationFrame(frame)
} catch (e) {
  fail(e)
}
