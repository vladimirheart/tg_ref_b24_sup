# Историческая модель SQLite

Статус проверен 08.12.2026: прежняя multi-SQLite topology выведена из runtime.
Этот документ сохраняет старый навигационный путь, а не инструкцию запуска.

Текущая SQL-БД — PostgreSQL. `spring-panel`, `java-bot` и child-процессы
не выбирают SQLite datasource; `APP_DB_MODE=sqlite` отвергается. Отдельных
рабочих settings/identity/bot SQLite-контуров нет. Сохранившиеся `.db` и
schema snapshots относятся к offline истории и не запускают fallback/import.

Действующие документы: [данные и владельцы](../database_distribution.md),
[настройки](../configuration.md), [периметр старых данных](../SQLITE_BOOTSTRAP_PERIMETER.md),
[миграции](migration-guide.md).
