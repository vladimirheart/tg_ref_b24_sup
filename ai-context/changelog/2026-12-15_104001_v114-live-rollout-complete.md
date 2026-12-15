# Применена V114 и установлен проверенный комплект

Время: 15.12.2026, около 10:40 МСК.

Промты пользователя:

- «делай миграцию. нужна работа на исправленном решении».
- «достаточно быстро. первый ответ примерно 2 сек. второй 1 и регистрация с номером около 3-х секунд».

Области: рабочая PostgreSQL, db-migrate/ops-worker/panel-web/bot-runner,
задача 01-382 и task-list, docs/README.md, отчёты аудита и выпуска.

- Проверенный full-source образ привязан к commit 91959732 по 2991 release inputs с нормализацией только EOL; JAR не патчились и не пересобирались после валидации.
- Custom pg_dump и private конфигурация сохранены, isolated restore + V114 GREEN. Первая диагностическая SQL-проверка была исправлена после RED: клиентов нужно считать из tickets, отдельной clients-таблицы нет. Ошибка и очистка стенда сохранены.
- Рабочий migrator exit 0, V114, неизменная история V1–V113, без backfill. DDL ограничен lock timeout 5s / statement timeout 60s. Одноразовый migrator удалён после сохранения журнала.
- Worker обновлён до включения capability; web с V2 и runner/три child переведены на образ sha256:56dd1246263c458693f3ebf6b3476738bb465013fd32e77825e3fb722a76b77b. Инфраструктурные контейнеры/volumes не пересоздавались, Nginx перечитал upstream.
- ENV/mounts/host limits сохранены, кроме намеренного V2 flag. Web15, worker/runner6, child5/20, PostgreSQL550. По scoped credentials каждого child свой capability API возвращает200/V2, чужой403.
- HTTP probe исправлен после диагностических RED: для JSON API нужен Accept application/json; проверка статики должна использовать существующий bundled JS. Продуктовый код ради probe не менялся. Финальные14HTTP и runtime probes GREEN.
- Живое обращение tst: пользователь получил номер примерно за3сек; inbox404,3мс, receipt и SUPPORT_CHAT SENT по1попытке, один root/receipt/notice, owner identity сохранён. Новых inbox failures, JDBC pending или DB locks нет.
- Четыре старые inbox errors августа и пять feedback DLQ не replay/purge. Общая матрица UI/feedback/SSE и остаточная высокая p95 списка честно отделены от подтверждённого live-сценария.
- Задача 🟣, deployment=true, production_migration=true, V2=true. Старые образы и backup сохранены; rollback/restore primary не выполнялись. Commit/push метаданных остаются ручными.
