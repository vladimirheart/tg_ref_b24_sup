# Данные и хранилища

Актуально на 08.12.2026.

| Хранилище | Назначение | Входит в восстановление установки |
| --- | --- | --- |
| PostgreSQL | Обращения, сообщения/анкеты, пользователи, права, задачи, проекты, настройки доменов, audit/outbox/receipts, JDBC sessions | Да |
| RabbitMQ | Очереди и состояние интеграционной доставки | Да, по согласованному recovery сценарию |
| Redis | Координация, UI fanout, cache/временные sessions | По процедуре роли; не подменяет PostgreSQL |
| S3/MinIO | Object data и metadata объектов | Да |
| Каталог attachments | Существующие локальные вложения и поддерживаемые локальные paths | Да, пока есть используемые ссылки |
| Shared config и encryption key | Конфигурация установки и доступ к encrypted credentials | Да, отдельно и приватно |

`spring-panel` владеет бизнес-схемой. Child-боты получают scoped transport
principals и internal API, а не полный набор прав владельца БД.
`db-migrate` — владелец schema migrations в разделённом Compose-контуре.
Старые per-channel SQLite-файлы не выбираются как runtime fallback.

Отдельные Java DataSource aliases не доказывают существование отдельных живых
SQLite-БД: смотрите фактическую PostgreSQL-конфигурацию и подключения.
Один image/code checkout не содержит всех данных установки.

[Миграции](db/migration-guide.md) · [backup/restore](runbooks/production-backup-recovery.md)
· [пути](database-paths.md) · [lifecycle](IGUANA_DATA_LIFECYCLE_AND_STORAGE_STRATEGY.md).
