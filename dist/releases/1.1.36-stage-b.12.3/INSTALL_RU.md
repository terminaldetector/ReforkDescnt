# Установка Ungravity Sol B.12.3

1. Запустите Minecraft 1.21.1 с Fabric Loader и Java 21. Для кубического стека используйте Loader 0.19.5 или новее.
2. Поместите [Ungravity JAR](drmd-6dof-1.1.36-stage-b.12.3-fabric-1.21.1.jar) и [Fabric API 0.116.15 для Minecraft 1.21.1](https://maven.fabricmc.net/net/fabricmc/fabric-api/fabric-api/0.116.15%2B1.21.1/fabric-api-0.116.15%2B1.21.1.jar) в `mods`. Уберите предыдущую версию Ungravity из этого профиля.
3. Для кубического Континуума и Луны отдельно установите [Better Cubic Chunks 0.1.1+mc1.21.1](https://www.curseforge.com/minecraft/mc-mods/better-cubic-chunks/files/9091780) и [Distant Horizons Cubic 3.3.4+cubic.1](https://github.com/falling-colud/Distant-Horizons-Cubic/releases/tag/3.3.4%2Bcubic.1). Полный набор версий и адресов загрузки, включая Sodium и Iris, указан в [скрипте локальной сборки](../../../scripts/package_cubic_stack.py).
4. Для нового мира с Луной 70 000³ установите `"positionPacking": "HUGE"` в `config/bettercubicchunks.json`, перезапустите игру и выберите пресет «Континуум · Луна архонтов». Для существующего мира сохраните его исходный формат координат. На выделенном сервере используйте те же версии модов и формат.

Соберите локальный комплект с автоматически загружаемыми зависимостями командой `./gradlew packageCubicRenderStack` из исходного коммита ниже. Готовый комплект появится в `build/cubic-stack/`.

Исходный коммит `cb89ce4b184c2958e73509d3be679c97a4c50c66`. [SHA-256 публичного JAR](SHA256SUMS) · [Что проверено](VERIFICATION_RU.md)
