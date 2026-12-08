# Переменные окружения

Актуально на 08.12.2026. Автоматически проверяемый каталог явных переменных:
[каталог окружения](reference/environment-catalog.md). Он строится только из
отслеживаемых примеров, config и исходников; рабочий `.env` не публикуется.

## Контекст значения

`.env` используется Compose/helper scripts, `application.yml` — Spring,
child environment — ограниченным контрактом supervisor. Одна переменная может
иметь разные defaults в локальном запуске и в конкретном service Compose.
Не считайте значение из общей секции итоговым значением каждой роли.

| Группа | Ключевые параметры | Назначение |
| --- | --- | --- |
| Роль процесса | `APP_RUNTIME_ROLE`, `APP_INSTANCE_ID`, `APP_RUNTIME_EXIT_AFTER_MIGRATION` | Назначение JVM и завершение migrator |
| PostgreSQL | `APP_DB_MODE`, `SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME`, `SPRING_DATASOURCE_PASSWORD` | Единственный SQL runtime |
| Пул web | `APP_PANEL_WEB_DB_MAX_POOL_SIZE` | Compose default 15 для panel-web |
| Общий panel JVM pool | `APP_POSTGRES_POOL_MAX_SIZE` → `APP_DB_MAX_POOL_SIZE` | Общий Compose default 6 для прочих panel service JVM |
| Child pools | `APP_BOT_DB_MIN_IDLE`, `APP_BOT_DB_MAX_POOL_SIZE`, `APP_BOT_DB_IDLE_TIMEOUT_MS` | Defaults 5/20/120000ms; supervisor передаёт child через APP_DB_* |
| Вместимость PostgreSQL | `APP_POSTGRES_MAX_CONNECTIONS` | Compose default 550, общий лимит сервера |
| SQL diagnostics | `APP_POSTGRES_LOG_MIN_DURATION_STATEMENT`, `APP_POSTGRES_LOG_LOCK_WAITS`, `APP_POSTGRES_STAT_STATEMENTS_TRACK` | Defaults 500ms/on/top |
| RabbitMQ | `SPRING_RABBITMQ_*`, `APP_INTEGRATION_TRANSPORT_MODE` | Соединение backend с broker, режим rabbitmq |
| Координация | `APP_COORDINATION_MODE`, `APP_COORDINATION_REQUIRED_FOR_POSTGRESQL` | Redis coordination в полном Compose |
| UI events | `APP_UI_EVENT_FANOUT_MODE`, `APP_UI_EVENT_FANOUT_CHANNEL` | Межпроцессная доставка UI-событий |
| Объекты | `APP_STORAGE_OBJECT_MODE`, `APP_STORAGE_OBJECT_*` | S3 endpoint/bucket/region/credentials/fallback |
| Host mounts | `IGUANA_SHARED_CONFIG_DIR`, `IGUANA_ATTACHMENTS_DIR`, `IGUANA_LOGS_DIR` | Пути данных вне образа |
| Internal API | `APP_INTERNAL_BOT_API_TOKEN`, `APP_INTERNAL_BOT_API_SIGNATURE_SECRET`, `APP_INTERNAL_BOT_API_REQUIRE_REQUEST_SIGNATURE` | Control-plane authentication/signing |
| Сессии | `APP_SECURITY_REMEMBER_ME_KEY` | Подпись remember-me, сохраняется между рестартами |
| Credentials | `MONITORING_CREDENTIALS_MASTER_KEY` | Доступ к зашифрованному хранилищу |
| Bootstrap admin | `APP_SECURITY_BOOTSTRAP_ADMIN_USERNAME`, `APP_SECURITY_BOOTSTRAP_ADMIN_PASSWORD` | Первичная учётная запись согласно bootstrap policy |
| Боты | `APP_BOT_AUTO_START_ENABLED`, `APP_BOT_LAUNCH_MODE`, `APP_BOT_EXECUTABLE_JAR_*` | Запуск активных каналов supervisor |
| Business/GENERAL | `APP_MULTIBUSINESS_*` | Явные флаги включения доменных возможностей |
| Восстановление входа | `APP_ACCESS_RECOVERY_*` | Rate limits, задержка ответа, trusted proxies, retention |
| Образы/реплики | `IGUANA_PANEL_IMAGE`, `IGUANA_PANEL_WEB_REPLICAS`, `IGUANA_OPS_WORKER_REPLICAS` | Выпуск и масштабирование |
| Docker retention | `IGUANA_DOCKER_AUTO_CLEANUP`, `IGUANA_DOCKER_IMAGE_RETENTION_HOURS`, `IGUANA_DOCKER_CLEANUP_INTERVAL_HOURS` | Обслуживание собственных старых untagged images |

## Секреты

Штатный preflight отклоняет placeholders. Internal API token и remember-me key
должны соответствовать проверкам безопасной длины/значения; bootstrap создаёт
собственные значения. Master key credentials не заменяется при обычном выпуске.
Provider tokens задаются владельцем канала и не передаются в открытые UI-ответы.
Ротация persisted credentials меняет не только `.env`: см.
[процедуру](runbooks/persisted-credential-rotation-apply.md).

## Лимиты и время

Пул — это одновременные обращения к JDBC, не число операторов/диалогов.
SQL role connection limit действует суммарно на логин, Hikari maximum — на JVM,
PostgreSQL max_connections — на сервер. Учитывайте replicas, channels и резерв.
Снижение minimumIdle не ограничивает число диалогов; увеличение pool size не
устраняет блокировки транзакций.

Поставляемые Nginx/Spring отключают прежние byte caps загрузки. Дополнительный
внешний proxy или API провайдера может вернуть свой отказ; parser сохраняет
полученную причину, а не угадывает размер.

[Конфигурация](configuration.md) · [роли](runtime-deployment-roles.md)
· [SSE и пулы](runbooks/sse-child-pools.md).
