## Ungravity Sol · Minecraft Forge 1.21.1

[Установка Forge 52.1.2, сборка и ограничения](FORGE.md). Команда `./gradlew packageForge` собирает один игровой JAR для клиента и выделенного сервера. Для проверки используйте новый мир. Поддержка прежних кубических сохранений пока остаётся в Fabric FULL.

## Текущая работа и следующая задача

[63/99 закрыто, 36 открыто](docs/v8/TASK20_ROUND3_2026-11-19.md) · [План направлений от 18 ноября](docs/v8/REMAINING_WORK_2026-11-18.md) · [Реестр 99 задач](docs/v8/TASKS.yaml) · [Сборка9226e7a0](dist/snapshots/2026-11-18-9226e7a0/README.md). Для следующей задачи выбрать ветку `main`. Полные ТЗ остаются открытыми; точные границы текущих проверок сохранены в отчёте и snapshot.

# DRMD 6DOF

Descent/Prey-inspired 6DoF game project built on Minecraft as a technical base. Minecraft is not the
design target: flight, combat, traversal and rendering are being reshaped around the project.

The original Fabric build targets **Minecraft 1.21.1 and Java 21**. Minecraft 26.3 is outside the declared compatibility
range. The current implementation and its limits are tracked in
[`docs/PROJECT_STATUS.md`](docs/PROJECT_STATUS.md); design and migration notes are linked there.

Ready-to-install compiled mod: **[1.1.21-actors.1](dist/releases/1.1.21-actors.1/)**.
The JAR is committed directly to this repository with installation notes, SHA-256 and the
exact locally tested source revision. See [available builds](dist/README.md) for download links
and acceptance limits. GitHub Actions results are recorded separately from the local checks.

## Fabric build

Use JDK 21:

```bash
./gradlew test runGametest build
```

The jar is written to `build/libs/`. GitHub Actions also runs a real-client render check and publishes
build artifacts under **Actions → Build DRMD 6DOF**.

## Fabric installation

Use Minecraft **1.21.1** with Fabric Loader, Fabric API for 1.21.1, and the same DRMD jar on client and server.
Use a fresh save when testing world-generation settings; existing saves retain their generated height
and seeded world type.

### Локальная версия с Better Cubic Chunks и Distant Horizons Cubic

`./gradlew packageCubicStack` соберёт отдельный файл `build/cubic-stack/*-cubic-stack-local.jar`.
Для сборки нужен Python 3.11 или новее.
Задача скачивает у издателей три зафиксированные зависимости, проверяет SHA-256 и помещает
их неизменённые JAR в архив через стандартное вложение Fabric. В профиль Minecraft 1.21.1
с Fabric Loader 0.19.5 или новее и Java 21 положи этот один файл. Если в профиле уже стоят
Ungravity, Better Cubic Chunks, Distant Horizons или Fabric API, убери их отдельные JAR,
чтобы загрузчик выбрал проверенный комплект.

В сборку входят Better Cubic Chunks 0.1.1, неофициальный Distant Horizons Cubic 3.3.4+cubic.1
и Fabric API 0.116.15. Обычный `remapJar` по-прежнему выдаёт самостоятельное издание Ungravity.
Вложенный комплект предназначен для личной установки согласно условиям Better Cubic Chunks.
Следующая сборка может использовать скачанный кэш через `./gradlew --offline packageCubicStack`.

Для клиента `./gradlew packageCubicRenderStack` собирает `build/cubic-stack/*-cubic-render-stack-local.jar`
со встроенными Sodium 0.8.13 и Iris 1.8.14-beta.1. Положи в `mods` этот файл и убери отдельные
JAR Sodium и Iris, а также базовый `*-cubic-stack-local.jar`, если он там есть. Комплект
поставляется без шейдерпаков. Для выделенного сервера подходит базовый комплект.

Для нового лунного мира в меню создания открой «Ещё» → «Наборы данных» и включи
«Ungravity — лунный мир». Во вкладке «Мир» выбери тип «Ungravity: лунный мир».
Луна занимает 50 000 × 50 000 блоков по X/Z в том же Overworld.
Точка посадки осталась около X=2048, Y=10000, Z=0. Сплошной каменный объём начинается с Y=4096
и тянется от X=1024 на восток, оставляя земной спавн за пределами лунного контура.
Этот рельеф применяется при генерации новых кубов. Уже записанные кубы сохраняют свои блоки.
На выделенном сервере при создании мира укажи `level-type=drmd:lunar` и
`initial-enabled-packs=vanilla,drmd:lunar_column` в `server.properties`.

Для руководства «Сборка BlockBody» объедини обычную книгу и красную пыль в сетке крафта.

[Better Cubic Chunks и лицензия](https://www.curseforge.com/minecraft/mc-mods/better-cubic-chunks/license) ·
[Distant Horizons Cubic и исходники](https://github.com/falling-colud/Distant-Horizons-Cubic/releases/tag/3.3.4%2Bcubic.1) ·
[Fabric API](https://github.com/FabricMC/fabric) ·
[Sodium и лицензия](https://github.com/CaffeineMC/sodium) ·
[Iris и исходники](https://github.com/IrisShaders/Iris)

## In-game settings

- **DRMD World Generation** in Create World selects the mode, preset, seed and bonus chest for
  that save. Vanilla uses the standard terrain generator and all three dimensions. With Better
  Cubic Chunks, **Ungravity Continuum** and **Infinity Psychedelic** each create a single Overworld.
- On a dedicated server, set `level-type=drmd:ungravity_continuum` or
  `level-type=drmd:infinity_psychedelic` before creating the save. The presets and their required
  data packs load with the matching Cubic Stack. A save retains its generator selection in
  `level.dat` and records its active profile in `data/drmd_world_profile.dat`.
- Continuum has a descent shaft around X=256, Z=0 and a moving asteroid near `(0, 4096, 0)`.
  `/drmdasteroid status` shows it when its nearby volume is available. The Infinity route begins
  at the dock and runs east from the cube chambers into the fractal tunnels.
- **DRMD Settings**, from the pause screen or `,`: cockpit/HUD, world view, portal view, flight feel,
  ship and diagnostic controls.

The cubic snapshots are supplemental recordings of loaded vanilla sections. They do not provide a
CubicChunks world engine or replace vanilla chunk generation, lighting or rendering.

## Flight controls

| Input | Action |
|---|---|
| `H` | Toggle 6DoF |
| `WASD` | Thrust |
| `Space` / `Ctrl` | Move up / down in ship-local space |
| `Q` / `E` | Roll |
| `Shift` | Dash |
| `R` | Afterburner |
| `F` | Flight assist |
| `M` | Weapon workshop |

See [`docs/CONTROLS.md`](docs/CONTROLS.md) for the current bindings and configuration.

## Current systems

- Inertial 6DoF flight and the Pyro GX as a separate vehicle entity.
- Local gravity, gravity torches, magnetic anomalies and targeted structural destruction.
- Descent weapons, enemy roles, industrial landmarks and optional world templates.
- Experimental portal and mirror views, hybrid voxel rendering for marked materials, and distant
  surface projection. These systems have separate completion limits documented in project status.

The Pyro uses a procedural model until an exported DXX model asset is available. The design target and
exact current boundary are recorded in [`docs/PROJECT_STATUS.md`](docs/PROJECT_STATUS.md).

## Активация порталов Fusion

Поставьте две портальные панели (либо два заряженных зеркала) лицом друг к другу
в одном измерении, в свободном коридоре длиной до 24 блоков. Одно попадание из
Fusion Cannon в лицевую сторону любого конца активирует оба. Минимального заряда
достаточно; ключи резонанса не нужны. При установке пара остаётся выключенной.

Партнёр должен находиться в загруженном чанке; через стены связь не создаётся.
Повторное попадание сохраняет активную пару. Старые сохранённые связи работают,
старые ключи больше не активируют порталы и исключены из крафта/творческой вкладки.
