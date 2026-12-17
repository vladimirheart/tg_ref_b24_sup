# Сборка Java-ботов

Актуально на 08.12.2026. Требуется JDK 25. Runtime ботов — multi-module Maven
project в `java-bot`, Maven Wrapper закреплён на 3.9.16.

```powershell
.\java-bot\mvnw.cmd -f java-bot/pom.xml package
.\java-bot\mvnw.cmd -f java-bot/pom.xml -pl bot-telegram -am package
.\java-bot\mvnw.cmd -f java-bot/pom.xml test
```

В Bash используйте `./java-bot/mvnw -f java-bot/pom.xml ...`.
`-pl` выбирает модуль, `-am` собирает его зависимости. Wrapper требует явной цели.
Для основных transport artifacts используются модули `bot-telegram`, `bot-vk`,
`bot-max`, общая логика находится в `bot-core`.

Штатный запуск активного канала выполняет supervisor `bot-runner` через панель.
Ручной `java -jar` не является готовым production-сценарием: child требует
каноническую identity канала, внутренний API и scoped transport credentials.
Не запускайте второй consumer того же канала одновременно с supervisor.
Неудачный запрошенный запуск восстанавливается с ограниченной частотой;
ручной «Стоп» отменяет повторы до нового старта.
[Поведение и диагностика восстановления](runbooks/bot-process-recovery.md).

Артефакты полного Docker image размещаются как `dist/bot-telegram-runtime.jar`,
`dist/bot-vk-runtime.jar`, `dist/bot-max-runtime.jar` под `java-bot` в image.
Сохраняйте соответствие backend/child contract при обновлении.

[Контракт runtime](BOT_RUNTIME_CONTRACT.md) · [настройка VK](vk_bot_setup.md)
· [настройка MAX](max_bot_setup.md) · [изолированная feedback приёмка](../java-bot/bot-feedback-acceptance/README.md).
