# Перенос Iguana на другую Windows-машину

Проверено по исходникам 08.12.2026. Переносить нужно согласованный state
контура, а не только checkout. Штатный runtime — PostgreSQL; SQLite не
подключается как fallback. Окно остановки, RPO и план возврата согласуются
до финального копирования.

## Пакет переноса

- Проверенный source/release image и его digest, Compose-файлы/overrides,
  project name и инструкция запуска. Для исходников нужен JDK 25; Docker
  image содержит соответствующий JRE.
- PostgreSQL backup с checksum и проверенным restore; нужные broker state/
  definitions, Redis state и квитанции доставки по плану восстановления.
- Object storage, локальные файлы, которые действительно используются
  выбранной конфигурацией, и metadata из согласованного снимка БД.
- **Внешний** `IGUANA_SHARED_CONFIG_DIR`, скрытые control-файлы, секреты и
  master keys. Репозиторный `config/shared` — seed, не копия рабочих настроек.
- Приватный manifest путей, версий, размеров/hash и результатов проверки.

Снимок `tools/preserve-local-state.py` полезен для checkout, но не заменяет
backup PostgreSQL/object storage и сам не обходит все внешние каталоги.
Подробная процедура: [backup/restore](runbooks/production-backup-recovery.md).

## Подготовка и переключение

1. Подготовить Docker/Linux engine, диски, сетевые маршруты, DNS/TLS и
   закрытые ACL на секреты. Сверить ресурсы и свободное место.
2. Остановить intake/писателей на финальный согласованный снимок. Сохранить
   старый узел для возврата, но не запускать двух владельцев одного канала.
3. Перенести и проверить backup/config/files; восстановить в выбранные
   volumes/каталоги. Сохранить RabbitMQ node identity: новый hostname с тем же
   Mnesia volume может выглядеть как пустой брокер.
4. Задать пути и адреса новой машины, сохраняя нужные secrets/идентичности.
   Не запускать bootstrap с `-Force` поверх восстановленных данных.
5. Проверить Compose без вывода секретов, выполнить совместимые миграции
   только через db-migrate, затем поднять нужные роли.
6. Проверить вход/права, настройки, историю/файлы, каналы, SSE с другого
   компьютера, очередь операций и фактическую доставку тестового обращения.

## Если панель выглядит пустой

Проверить фактический datasource/database, project/volume identities,
external shared config, schema history и object storage. Не подставлять
старые root `*.db` и не создавать новую пустую БД для обхода ошибки.
При проблеме доставки не очищать очереди и не повторять UNKNOWN/SENDING.

Исторические `.db`, WAL, старые логи и снимки переносить отдельно только при
необходимости расследования. `target`, node_modules и build caches обычно
не являются runtime state; удалять исходные данные до проверки переноса нельзя.

[Windows setup](windows_setup.md) · [контур Docker](docker-production-contour.md)
· [контроль выпуска](runbooks/production-launch-checklist.md).
