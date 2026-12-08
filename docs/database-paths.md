# Пути к данным и runtime-каталогам

Актуально на 08.12.2026. Каноническая SQL БД задаётся PostgreSQL JDBC URL,
а не именем локального `.db` файла.

| Настройка/путь | Назначение |
| --- | --- |
| `SPRING_DATASOURCE_URL` | PostgreSQL адрес приложения |
| `SHARED_CONFIG_DIR` | Shared config внутри процесса |
| `IGUANA_SHARED_CONFIG_DIR` | Host mount shared config для Compose |
| `IGUANA_ATTACHMENTS_DIR` | Host mount вложений |
| `IGUANA_LOGS_DIR` | Host mount журналов |
| `/opt/iguana/config/shared` | Shared config в контейнере |
| `/opt/iguana/attachments` | Вложения в контейнере |
| `/opt/iguana/logs` | Журналы в контейнере |

Compose также использует named volumes PostgreSQL, RabbitMQ, Redis и MinIO.
Имена volumes зависят от Compose project name. Проверьте реальный mount до
переноса/очистки, а не только значение в примере. Не удаляйте volume по его
внешнему сходству с временным каталогом.

Исторические `APP_DB_*` path aliases, `SUPPORT_BOT_DATABASE_PATH` и старые
per-channel shards не включают поддерживаемый SQLite runtime. Для происхождения
таких файлов: [историческая граница](SQLITE_BOOTSTRAP_PERIMETER.md).

[Хранилища](database_distribution.md) · [перенос](IGUANA_TRANSFER_WINDOWS.md)
· [резервирование](runbooks/production-backup-recovery.md).
