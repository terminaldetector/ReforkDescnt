# Ungravity Sol · 1.1.36-stage-b.12.4-forge.2

Minecraft Java 1.21.1 · [Minecraft Forge 52.1.2](https://files.minecraftforge.net/net/minecraftforge/forge/index_1.21.1.html) · Java 21

## Обычный мир

Поместите `drmd-6dof-1.1.36-stage-b.12.4-forge.2.jar` в пустую папку `mods` отдельного профиля. Для сетевой игры нужен тот же файл на сервере. MixinExtras 0.4.1 уже включён. H переключает 6DoF, N открывает оснащение дрона, F5 меняет камеру.

## Кубический мир и Луна

Выберите отдельный чистый профиль Forge. Настройка HUGE меняет упаковку координат и ограничивает X/Z примерно до ±2,1 млн блоков. Не открывайте старые миры и не меняйте упаковку существующего мира. На сервере и всех клиентах должны совпадать режим HUGE, версия ядра и набор модулей.

### Установка на Windows

Распакуйте архив **за пределами папки игры**. Из каталога распаковки запустите в PowerShell команду с путём к новому профилю Forge.

```powershell
.\install-cubic.ps1 -Instance 'D:\Minecraft\Ungravity-Forge'
```

Скрипт проверяет файлы, скачивает оригинал Better Cubic Chunks с CDN CurseForge и сверяет SHA-256. Установка прерывается при наличии модов, конфигурации Better Cubic Chunks или обнаруженных миров. Если запуск скриптов ограничен, используйте ручную установку.

### Ручная установка на клиенте или сервере

1. Скопируйте папку `mods` из архива в каталог нового профиля. Основной JAR уже лежит внутри.
2. Скачайте [оригинальный Better Cubic Chunks 0.1.1 для 1.21.1](https://mediafilez.forgecdn.net/files/9091/779/bettercubicchunks-neoforge-0.1.1%2Bmc1.21.1.jar) и сохраните его точно по пути ниже. [Страница издателя](https://www.curseforge.com/minecraft/mc-mods/better-cubic-chunks/files/9091779). SHA-256 файла `75cfdea5ee7316c02eecbe803947a1f53254f4020115282f0c2c2f0fbe21e1ab`.
3. Скопируйте `templates/bettercubicchunks.json` в `config/bettercubicchunks.json` до первого запуска.

```text
config/bettercubicchunks.json
mods/drmd-6dof-1.1.36-stage-b.12.4-forge.2.jar
mods/ungravity-cubic-locator.jar
mods/ungravity/ungravity-cubic-platform.jar
mods/ungravity/bettercubicchunks-neoforge-0.1.1+mc1.21.1.jar
```

Загрузчик остаётся Forge. Адаптер подключает общее ядро из указанной версии JAR через сервисы платформы и реализует сетевой протокол 5. Файл издателя остаётся неизменным. Не перемещайте его в корень `mods`. Загрузка других модов NeoForge этим способом не поддерживается.

### Создание мира

Выберите «Континуум · Луна архонтов 70 000³». В новом мире один Overworld, диапазон от Y=−16 384 до Y=523 295. Границы Луны по высоте проходят через Y=10 064 и Y=80 063. Для выделенного сервера до генерации укажите в `server.properties`

```properties
level-type=drmd:ungravity_cubic_moon
initial-enabled-packs=vanilla,drmd:world_profiles,drmd:ungravity_continuum,drmd:ungravity_cubic_moon
initial-disabled-packs=drmd:lunar_column,drmd:advanced_column,drmd:aeris_demo
```

Для осмотра верхней поверхности в новом тестовом мире с разрешёнными командами переключитесь в режим наблюдателя и выполните `/tp @s 2088 80072 8 0 60`.

## Совместимость

Переход существующих сохранений Fabric не проверен. Distant Horizons Cubic, Sodium, Iris и Voxy не входят. Обработчик Voxy уступает дальний рельеф и облака после законченного прохода Voxy, кроме вложенных видов порталов и зеркал. Для Minecraft 1.21.1 [официальный Voxy](https://modrinth.com/mod/voxy/versions) и [voxy-forged](https://github.com/falling-colud/voxy-forged) требуют других загрузчиков. Запуск Voxy на Forge 52 не подтверждён.

## Сборка

Linux, JDK 21, Python 3.10+ и curl. Из корня репозитория выполните

```bash
./gradlew build packageForgeCubic
```

Результаты находятся в `build/libs`. Основные исходники Forge находятся в `src/main`. Для компиляции подготавливается патченный Minecraft Forge, для имён исходников используются Yarn и Tiny Remapper. В продакшене имена Mojmap. Сборка не требует Loom или Fabric Loader. Необязательные модули `src/cubicLocator` и `src/cubicForge` собираются напрямую в Mojmap. Оригинальный файл BCC используется как зависимость компиляции и не распространяется с архивом.

Кэш можно задать через `-PforgeWorkDir=/путь/к/отдельному/кэшу`. После загрузки зависимостей доступен режим `--offline`. Для проверки сохранения запустите `python3 scripts/forge/verify_cubic.py /путь/к/установленному/серверу` на Linux с установленными модулями и принятой EULA. Скрипт создаёт изолированный мир, сверяет высотные блоки и их контрольные координаты после повторного запуска и сохраняет журналы в отдельной папке.
