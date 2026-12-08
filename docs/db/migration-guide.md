# Миграции PostgreSQL

Актуально на 08.12.2026. Единственная рабочая SQL-цепочка находится в
`spring-panel/src/main/resources/db/migration/postgresql` и управляется Flyway.
Hibernate не создаёт/обновляет бизнес-схему (`ddl-auto: none`).

## Изменение схемы

1. Добавьте новую версионированную SQL migration после существующих номеров.
2. Не меняйте уже применённую migration ради совпадения checksum.
3. Проверьте обновление существующей копии БД, constraints, данные и rollback.
4. Проверьте все использующие схему роли и права scoped child principals.
5. Применяйте schema change отдельным контролируемым этапом выпуска.

В split-контуре one-shot `db-migrate` выполняется до сервисов. В локальном
`all` startup семантика зависит от конфигурации роли; не запускайте две
независимые цепочки создания schema. На ревизии документации последний SQL-файл
имеет номер V112; установленное состояние подтверждает `flyway_schema_history`.

Out-of-order отключён. Автоматический `repair` не является штатным способом
скрыть несовпадение применённой схемы. Сначала установите причину расхождения.
Старые SQLite/MySQL/Alembic команды не являются поддерживаемым production migration path.

## Проверка

Проверяйте Flyway history/count/checksum до и после выпуска, восстановление
backup и фактическую работу изменённых API/очередей. Тестовые миграции выполняйте
на отдельной PostgreSQL. Наличие файла SQL не подтверждает его применение в рабочей БД.

[Обзор хранилищ](../database_distribution.md) · [rehearsal](../runbooks/postgresql-cutover-rehearsal.md)
· [выпуск](../runbooks/production-launch-checklist.md).
