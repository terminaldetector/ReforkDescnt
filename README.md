# Ungravity Sol · Minecraft Forge 1.21.1

**Sol 82 · NeoForge 21.1.219** — [быстрая смена режима игры по F6](SOL82_QUICK_MODE.md)

**Sol 81 · NeoForge 21.1.219** — [установка и изменения](SOL81_CONTINUUM.md) · [дальность и фактические изменения рельефа](SOL81_SURFACE_CHARTS.md) · [результаты проверки и оставшиеся проблемы](SOL81_VERIFICATION.md)

Для сборки полного комплекта используйте Java 21, Python с Pillow и `./gradlew packageSol -PsolDependencies=/путь/к/комплекту.zip`. Подойдёт локальный архив Sol с теми же версиями Better Cubic Chunks, Distant Horizons и Create либо его распакованный каталог. Задача сверяет SHA-256 трёх зависимостей и заново формирует настройки и ресурспаки. Готовый комплект появится в `build/sol/`.

**Архив Sol 80** — [установка и настройки](SOL80_CONTINUUM.md) · [открытые задачи и расхождения с ТЗ](SOL80_OPEN_POOL.md) · [38 моделей Pool 3](SOL80_MODELS.csv)

### Ветка Forge

[Установка и сборка](FORGE.md) · JDK 21 · Forge 52.1.2

`./gradlew build` собирает мод и запускает модульные тесты. `./gradlew packageForgeCubic` готовит дополнительный комплект для кубического мира. В нём Луна размером 70 000³ находится в том же Overworld. Для этого нужен новый профиль с режимом HUGE. Старые миры храните отдельно.

Для руководства «Сборка BlockBody» объедините обычную книгу и красную пыль в сетке крафта.

[Реестр задач](docs/v8/TASKS.yaml) · [Контрольная точка 19 ноября](docs/v8/TASK20_ROUND3_2026-11-19.md) · [Архив прежних сборок](dist/README.md)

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
