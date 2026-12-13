# Установщик Ungravity Sol

[Инструкция игроку](README.txt) также входит в ZIP для Windows.

Команда `./gradlew packageStackSetup` собирает оба комплекта и создаёт JAR и ZIP в `build/libs`. Для сборки нужны JDK 21 в PATH и окружение задач `packageForgeCubic` и `packageCreateCubic`. Используется тот же SHA-256 Distant Horizons Cubic, что и в `scripts/package_cubic_stack.py`. При сборке установщика сторонние моды в его ресурсы не копируются.

Установщик открывает окно при запуске без аргументов. Для установки из терминала после распаковки ZIP подходят следующие команды.

```sh
java -jar Ungravity-Setup.jar neoforge "instances/Sol Neo" --dh
java -jar Ungravity-Setup.jar forge "instances/Sol Forge" --offline
```

В командной строке DH включается флагом `--dh`. Флаг `--offline` разрешает использовать только локальные файлы и кэш. Установщик проверяет профиль, подготавливает недостающие файлы во временном каталоге и повторно проверяет профиль перед переносом. При ошибке переноса удаляются добавленные в этом запуске файлы, если их содержимое осталось неизменным. Существующий конфиг HUGE сохраняется.

После первой полной установки с `--dh` запустите `python3 scripts/forge/stack/verify_setup.py build/libs/*-setup.15.jar`. Необязательный второй аргумент задаёт домашний каталог, содержащий кэш `.ungravity/downloads`. Проверка использует временные профили.

## TLauncher 2.9382

`TLauncher.cmd` вызывает `java -jar Ungravity-Setup.jar --tlauncher [папка] [--offline]`.
Без пути сканируются папки versions стандартного каталога и пути minecraft.gamedir из настроек TL. Можно указать корень игры, versions либо отдельную папку сборки. Профили без modpack.version и неподдерживаемые версии пропускаются.

Скрипт проверяет TLauncherAdditional.json или старый файл версии. Для записей комплекта с совпадающим путём переключает NO_ACTIVE в ACTIVE. Файлы .deactivation проходят тот же контроль SHA-256, что и загрузки. Состояние BLOCK останавливает установку. Новые моды устанавливаются как локальные JAR в mods. Существующие учётные записи и выбор профиля в лаунчере не изменяются.

Тест `python3 scripts/forge/stack/verify_tlauncher.py build/libs/*-setup.15.jar` использует тот же кэш, что и verify_setup.py.
