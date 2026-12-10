# Ungravity 1.1.36-stage-b.6

Сборка для Minecraft 1.21.1, Fabric и Java 21. Исходный коммит `b261893121af24cc5798bf5b61a13743972e6e76`.

1. Установите Fabric API и поместите [JAR Ungravity](drmd-6dof-1.1.36-stage-b.6.jar) в `mods`.
2. Для кубического Континуума добавьте Better Cubic Chunks из дистрибутива автора. Проверенный стек использовал Better Cubic Chunks `0.1.1+mc1.21.1`, Distant Horizons Cubic `3.3.4+cubic.1`, Fabric Loader `0.19.5` и Fabric API `0.116.15+1.21.1`. Версии и источники загрузки зафиксированы в [сборочном скрипте](../../../scripts/package_cubic_stack.py).
3. Для кубической Луны создайте отдельный профиль Minecraft, установите `"positionPacking": "HUGE"` в `config/bettercubicchunks.json` и перезапустите игру. На выделенном сервере используйте такую же настройку у сервера и клиентов. При создании нового мира выберите **Континуум · Луна 70 000³**. Для старого сохранения `TALL` используйте его исходную упаковку координат.

Для локальной сборки со всем проверенным стеком доступны Gradle-задачи `packageCubicStack` и `packageCubicRenderStack`.

[SHA‑256 публичного JAR](SHA256SUMS) · [Результаты проверки и суммы приватных комплектов](VERIFICATION_RU.md)
