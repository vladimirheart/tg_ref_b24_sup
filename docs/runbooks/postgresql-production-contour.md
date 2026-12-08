# PostgreSQL в рабочем контуре

Проверено по исходникам 08.12.2026.

## Владельцы данных и подключений

PostgreSQL — единственная SQL-БД рабочего контура. `spring-panel` владеет
бизнес-данными, canonical owner identity, правами, inbox/outbox, квитанциями
и Flyway. `java-bot` работает через внутренний API и RabbitMQ; SQL child
ограничен транспортными таблицами и RLS, без доступа к бизнес-таблицам.
SQLite-файлы относятся к истории переноса, а не к запасной рабочей БД.

`db-migrate` выполняет миграции и завершается; web, worker и bot-runner
дожидаются его успеха. Не запускайте Flyway одновременно в каждой роли.
Текущий source содержит миграции до V112, но установленную версию проверяют
по `flyway_schema_history` выбранной БД. Данные не восстанавливают из старой
копии только для совпадения номера схемы со старым image.

## Ресурсы

| Уровень | Значение по умолчанию в production Compose |
| --- | --- |
| PostgreSQL `max_connections` | 550, `APP_POSTGRES_MAX_CONNECTIONS` |
| Максимум пула web | 15, `APP_PANEL_WEB_DB_MAX_POOL_SIZE` |
| Общий максимум backend-пула | 6, `APP_POSTGRES_POOL_MAX_SIZE` |
| Пул каждого child | minimumIdle 5, maximumPoolSize 20 |
| SQL connection limit управляемого child-login | 20 после V103 |

Это лимиты соединений, а не число операторов или диалогов. Нужен суммарный
бюджет по всем JVM/репликам плюс резерв администратору и обслуживанию.
Параметры фактической среды могут отличаться от default.

Сейчас `spring.jpa.open-in-view=true`, Hibernate использует
`DELAYED_ACQUISITION_AND_HOLD`. Не считать соединение гарантированно
освобождённым до окончания HTTP-запроса. Изменение этой модели требует
отдельной проверки lazy-доступа при рендеринге и транзакционных границ.

## Медленные действия и исчерпание пула

Сопоставить время действия, HTTP request ID, метрики Hikari и
`pg_stat_activity`: state, xact_start, wait_event, blocking PIDs. Долгое
`idle in transaction` и ожидающий FK INSERT могут быть причиной, даже если
CPU сервера невысокий. Увеличение пула не исправляет межтранзакционный
self-deadlock. Автозакрытие и follow-up используют
[durable очередь после commit](../architecture/transaction-boundaries.md).

Compose включает `pg_stat_statements`, журнал медленных запросов от 500 мс
и ожидания блокировок; bind parameters не журналируются. Настройка
существующего внешнего PostgreSQL и конкретные запросы диагностики:
[runbook](postgresql-query-diagnostics.md). Не выполнять массовый cancel/
terminate без определения владельца транзакции и последствий rollback.

## Остальная инфраструктура

Redis хранит coordination leases, общие bot sessions и fanout; JDBC хранит
общие HTTP sessions. RabbitMQ переносит события, object storage — файлы.
Один bot-runner управляет child-процессами; worker содержит singleton
workloads и по умолчанию один. Число web-реплик не размножает bot intake.

При потере Redis/Rabbit/object storage не подменять инфраструктуру локальным
fallback в рабочей среде. Readiness и реальные пути сообщений проверяются
отдельно: HTTP 200 не доказывает доставку клиенту.

См. [развёртывание](../docker-production-contour.md),
[роли](../runtime-deployment-roles.md), [backup/restore](production-backup-recovery.md),
[репетицию переноса](postgresql-cutover-rehearsal.md).
