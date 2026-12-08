# Граница исторических SQLite-данных

Проверено 08.12.2026. Рабочий SQL runtime — только PostgreSQL.

Приложение и дочерние боты не создают SQLite datasource. Режима
`APP_DB_MODE=worker` и временного bot-worker SQLite-хранилища нет.
Если инфраструктура недоступна, штатный запуск завершается ошибкой;
новая локальная БД не создаётся. Поддерживаемого live import/bootstrap
из старых `.db` в обычном запуске нет.

SQLite может встречаться в датированных аудитах, schema/log snapshots,
изолированных исторических fixtures и отрицательных тестах запрета режима.
Наличие таких файлов не меняет startup behavior. SQL-снимки в `docs/db`
снабжены историческими пометками и не применяются к PostgreSQL.

См. [текущее хранение](database_distribution.md),
[миграции](db/migration-guide.md) и [архивы восстановления](architecture/recovery-archive.md).
