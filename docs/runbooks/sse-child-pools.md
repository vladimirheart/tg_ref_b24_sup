# SSE и бюджет JDBC-соединений

Актуально на 08.12.2026.

| Область | Текущие defaults Compose/контракта |
| --- | --- |
| panel-web JVM | `APP_PANEL_WEB_DB_MAX_POOL_SIZE=15` |
| Общий panel service JVM | `APP_POSTGRES_POOL_MAX_SIZE=6`, передаётся как APP_DB_MAX_POOL_SIZE |
| Каждый child JVM | `APP_BOT_DB_MIN_IDLE=5`, `APP_BOT_DB_MAX_POOL_SIZE=20`, `APP_BOT_DB_IDLE_TIMEOUT_MS=120000` |
| PostgreSQL | `APP_POSTGRES_MAX_CONNECTIONS=550` |
| Managed child SQL role | Connection quota20 согласно provisioning послеV103 |
| SSE | Heartbeat 25s, streaming read timeout180s, buffering/cache off |

Пул ограничивает одновременные JDBC leases, а не активные диалоги или операторов.
Соединение возвращается после завершения использующего его пути/транзакции;
idle socket в пуле не означает занятую бизнес-операцию. minimumIdle — целевое
число тёплых соединений, maximumPoolSize — верхняя граница одной JVM.
SQL login quota суммируется по всем процессам этого логина.

## Передача настроек

Supervisor передаёт APP_BOT_DB_* в child как разрешённые APP_DB_MIN_IDLE,
APP_DB_MAX_POOL_SIZE и APP_DB_IDLE_TIMEOUT_MS. Фильтрация environment остаётся.
Изменение только `.env` без поддержки runtime contract не настраивает child.
Источник: [DataSourceConfig](../../java-bot/bot-core/src/main/java/com/example/supportbot/config/DataSourceConfig.java).

## SSE

Endpoints: `/api/events/stream`, `/api/general-tickets/events/stream`.
Web держит локальные emitters, Redis fanout приносит события между процессами.
Nginx direct/edge используют streaming location; обычный HTTP timeout не
увеличивается автоматически вместе с SSE. Access/session checks сохраняются.

Проверяйте соединение дольше 60s, heartbeat примерно раз 25s, отсутствие proxy
buffering, reconnect и fallback. SSE ускоряет обновление браузера, но не
заменяет очередь и provider acknowledgement при доставке клиенту.

## Диагностика нагрузки

Сопоставляйте Hikari active/idle/pending, PG application_name, длительность
транзакций, blocker PID и slow SQL. В текущем application.yml OSIV включён;
не предполагайте, что все HTTP paths отпускают JDBC до формирования ответа.
Большой pool не устраняет self-deadlock. Увеличение выше role quota даст новые
ошибки подключения; изменение quota без бюджета создаёт давление на PostgreSQL.

До изменения сохраните effective values всех ролей, число child JVM/replicas
и rollback config. После — проверьте healthy, connection counts и двустороннюю
доставку. Не применяйте повторноV103 только потому, что она упомянута в инструкции.

[SQL diagnostics](postgresql-query-diagnostics.md) · [транзакции автозакрытия](../architecture/transaction-boundaries.md)
· [роли](../runtime-deployment-roles.md).
