# Каталог переменных окружения

Сформирован из отслеживаемых примеров, конфигурации и исходников. Рабочий `.env` не читается.
Охват: `.env.example`, явные `${NAME}`/`${NAME:default}`, `System.getenv` и `$env:NAME` в выбранных config/source/scripts.
Не включает все неявные Spring relaxed-binding имена, динамические host-secret refs и произвольные shell-переменные.
Примеры не являются resolved production config: Compose overrides и environment роли имеют свой контекст.
Несколько значений в шаблоне обозначают разные примеры, а не одновременную настройку.
Значения секретов не публикуются. Полная семантика находится по ссылкам на владельцев настройки.

Обновление: `python tools/update-environment-docs.py`. Проверка: `python tools/update-environment-docs.py --check`.
См. [основные настройки](../environment_variables.md) и [конфигурацию](../configuration.md).

## AI

| Переменная | Пример из шаблона | Источники |
| --- | --- | --- |
| `AI_AGENT_LLM_API_KEY` | закрытое значение | [spring-panel/src/main/java/com/example/panel/service/AiControlledLlmService.java](../../spring-panel/src/main/java/com/example/panel/service/AiControlledLlmService.java) |

## ALERTMANAGER

| Переменная | Пример из шаблона | Источники |
| --- | --- | --- |
| `ALERTMANAGER_SECRETS_DIR` | закрытое значение | [scripts/docker-production-up.sh](../../scripts/docker-production-up.sh) |
| `ALERTMANAGER_TOKEN_BOOTSTRAP` | см. источник | [scripts/docker-production-up.sh](../../scripts/docker-production-up.sh) |

## ALLOW

| Переменная | Пример из шаблона | Источники |
| --- | --- | --- |
| `ALLOW_INSECURE_DEFAULTS` | см. источник | [scripts/docker-production-up.sh](../../scripts/docker-production-up.sh) |
| `ALLOW_LOCAL_DESTINATION` | см. источник | [scripts/docker-production-backup.sh](../../scripts/docker-production-backup.sh) |

## APP

| Переменная | Пример из шаблона | Источники |
| --- | --- | --- |
| `APP_ACCESS_RECOVERY_LOGIN_ATTEMPTS_PER_IP` | `100` | [.env.example](../../.env.example), [docker-compose.production-contour.yml](../../docker-compose.production-contour.yml), [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |
| `APP_ACCESS_RECOVERY_LOGIN_ATTEMPTS_PER_LOGIN` | `20` | [.env.example](../../.env.example), [docker-compose.production-contour.yml](../../docker-compose.production-contour.yml), [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |
| `APP_ACCESS_RECOVERY_METADATA_RETENTION_DAYS` | `90` | [.env.example](../../.env.example), [docker-compose.production-contour.yml](../../docker-compose.production-contour.yml), [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |
| `APP_ACCESS_RECOVERY_MINIMUM_RESPONSE_TIME` | `350ms` | [.env.example](../../.env.example), [docker-compose.production-contour.yml](../../docker-compose.production-contour.yml), [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |
| `APP_ACCESS_RECOVERY_RATE_WINDOW` | `15m` | [.env.example](../../.env.example), [docker-compose.production-contour.yml](../../docker-compose.production-contour.yml), [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |
| `APP_ACCESS_RECOVERY_REQUESTS_PER_IP` | `20` | [.env.example](../../.env.example), [docker-compose.production-contour.yml](../../docker-compose.production-contour.yml), [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |
| `APP_ACCESS_RECOVERY_REQUESTS_PER_LOGIN` | `5` | [.env.example](../../.env.example), [docker-compose.production-contour.yml](../../docker-compose.production-contour.yml), [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |
| `APP_ACCESS_RECOVERY_TRUSTED_PROXIES` | пусто | [.env.example](../../.env.example), [docker-compose.production-contour.yml](../../docker-compose.production-contour.yml), [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |
| `APP_ADMIN_PYTHON_EXECUTABLE` | см. источник | [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |
| `APP_ADMIN_REPOSITORY_ROOT` | см. источник | [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |
| `APP_ADMIN_STORAGE_INVENTORY_TIMEOUT` | см. источник | [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |
| `APP_BOTS_INFRASTRUCTURE_RABBITMQ_MANAGEMENT_PASSWORD` | закрытое значение | [docker-compose.production-contour.yml](../../docker-compose.production-contour.yml), [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |
| `APP_BOTS_INFRASTRUCTURE_RABBITMQ_MANAGEMENT_URL` | см. источник | [docker-compose.production-contour.yml](../../docker-compose.production-contour.yml), [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |
| `APP_BOTS_INFRASTRUCTURE_RABBITMQ_MANAGEMENT_USERNAME` | см. источник | [docker-compose.production-contour.yml](../../docker-compose.production-contour.yml), [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |
| `APP_BOT_AUTO_START_ENABLED` | `false` | [.env.example](../../.env.example), [docker-compose.production-contour.yml](../../docker-compose.production-contour.yml) |
| `APP_BOT_CHANNEL_ID` | см. источник | [java-bot/bot-core/src/main/resources/application-shared.yml](../../java-bot/bot-core/src/main/resources/application-shared.yml) |
| `APP_BOT_DB_IDLE_TIMEOUT_MS` | `120000` | [.env.example](../../.env.example), [docker-compose.production-contour.yml](../../docker-compose.production-contour.yml) |
| `APP_BOT_DB_MAX_POOL_SIZE` | `20` | [.env.example](../../.env.example), [docker-compose.production-contour.yml](../../docker-compose.production-contour.yml) |
| `APP_BOT_DB_MIN_IDLE` | `5` | [.env.example](../../.env.example), [docker-compose.production-contour.yml](../../docker-compose.production-contour.yml) |
| `APP_BOT_EXECUTABLE_JAR_MAX` | см. источник | [docker-compose.production-contour.yml](../../docker-compose.production-contour.yml), [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |
| `APP_BOT_EXECUTABLE_JAR_TELEGRAM` | см. источник | [docker-compose.production-contour.yml](../../docker-compose.production-contour.yml), [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |
| `APP_BOT_EXECUTABLE_JAR_VK` | см. источник | [docker-compose.production-contour.yml](../../docker-compose.production-contour.yml), [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |
| `APP_BOT_LAUNCH_MODE` | см. источник | [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |
| `APP_BOT_LOG_DIR` | `../logs` | [.env.example](../../.env.example), [java-bot/bot-core/src/main/resources/application-shared.yml](../../java-bot/bot-core/src/main/resources/application-shared.yml), [spring-panel/src/main/java/com/example/panel/service/BotProcessService.java](../../spring-panel/src/main/java/com/example/panel/service/BotProcessService.java) |
| `APP_BOT_LOG_PATH` | см. источник | [java-bot/bot-core/src/main/resources/application-shared.yml](../../java-bot/bot-core/src/main/resources/application-shared.yml) |
| `APP_BOT_PLATFORM` | см. источник | [java-bot/bot-core/src/main/resources/application-shared.yml](../../java-bot/bot-core/src/main/resources/application-shared.yml) |
| `APP_BOT_PREFERRED_PRODUCTION_LAUNCHER` | см. источник | [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |
| `APP_BOT_RECOMMENDED_ARTIFACT_DIRECTORY` | см. источник | [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |
| `APP_BOT_RECOVERY_ENABLED` | см. источник | [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |
| `APP_BOT_RECOVERY_INITIAL_BACKOFF` | см. источник | [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |
| `APP_BOT_RECOVERY_INTERVAL_MS` | см. источник | [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |
| `APP_BOT_RECOVERY_MAX_BACKOFF` | см. источник | [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |
| `APP_BOT_RUNNER_INTERNAL_API_BASE_URL` | см. источник | [docker-compose.production-contour.yml](../../docker-compose.production-contour.yml), [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |
| `APP_BOT_RUNNER_INTERNAL_API_REQUEST_TIMEOUT` | см. источник | [docker-compose.production-contour.yml](../../docker-compose.production-contour.yml), [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |
| `APP_BOT_STARTUP_POLL_INTERVAL` | см. источник | [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |
| `APP_BOT_STARTUP_READINESS_TIMEOUT` | см. источник | [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |
| `APP_COORDINATION_BOT_INGRESS_FOLLOWER_BACKOFF` | см. источник | [java-bot/bot-core/src/main/resources/application-shared.yml](../../java-bot/bot-core/src/main/resources/application-shared.yml) |
| `APP_COORDINATION_BOT_INGRESS_LEASE_TTL` | см. источник | [java-bot/bot-core/src/main/resources/application-shared.yml](../../java-bot/bot-core/src/main/resources/application-shared.yml) |
| `APP_COORDINATION_BOT_INGRESS_RENEW_INTERVAL` | см. источник | [java-bot/bot-core/src/main/resources/application-shared.yml](../../java-bot/bot-core/src/main/resources/application-shared.yml) |
| `APP_COORDINATION_BOT_JOB_LEASE_TTL` | см. источник | [java-bot/bot-core/src/main/resources/application-shared.yml](../../java-bot/bot-core/src/main/resources/application-shared.yml) |
| `APP_COORDINATION_BOT_SESSION_TTL` | см. источник | [java-bot/bot-core/src/main/resources/application-shared.yml](../../java-bot/bot-core/src/main/resources/application-shared.yml) |
| `APP_COORDINATION_LEASE_NAMESPACE` | см. источник | [java-bot/bot-core/src/main/resources/application-shared.yml](../../java-bot/bot-core/src/main/resources/application-shared.yml), [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |
| `APP_COORDINATION_MODE` | `direct`; `redis` | [.env.example](../../.env.example), [java-bot/bot-core/src/main/resources/application-shared.yml](../../java-bot/bot-core/src/main/resources/application-shared.yml), [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |
| `APP_COORDINATION_REQUIRED_FOR_POSTGRESQL` | `false`; `true` | [.env.example](../../.env.example), [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |
| `APP_DB_MODE` | `postgresql` | [.env.example](../../.env.example), [java-bot/bot-core/src/main/resources/application-shared.yml](../../java-bot/bot-core/src/main/resources/application-shared.yml), [spring-panel/src/main/resources/application-postgres.yml](../../spring-panel/src/main/resources/application-postgres.yml), [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |
| `APP_HTTP_PORT` | `8080` | [.env.example](../../.env.example), [docker-compose.production-contour.yml](../../docker-compose.production-contour.yml), [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |
| `APP_INSTANCE_ID` | см. источник | [docker/panel-entrypoint.sh](../../docker/panel-entrypoint.sh), [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |
| `APP_INTEGRATION_OUTBOX_DISPATCH_INTERVAL_MS` | см. источник | [docker-compose.production-contour.yml](../../docker-compose.production-contour.yml), [java-bot/bot-core/src/main/resources/application-shared.yml](../../java-bot/bot-core/src/main/resources/application-shared.yml) |
| `APP_INTEGRATION_RABBITMQ_INBOUND_CONCURRENCY` | см. источник | [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |
| `APP_INTEGRATION_RABBITMQ_INBOUND_DLQ` | см. источник | [java-bot/bot-core/src/main/resources/application-shared.yml](../../java-bot/bot-core/src/main/resources/application-shared.yml), [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |
| `APP_INTEGRATION_RABBITMQ_INBOUND_DLX` | см. источник | [java-bot/bot-core/src/main/resources/application-shared.yml](../../java-bot/bot-core/src/main/resources/application-shared.yml), [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |
| `APP_INTEGRATION_RABBITMQ_INBOUND_EXCHANGE` | см. источник | [java-bot/bot-core/src/main/resources/application-shared.yml](../../java-bot/bot-core/src/main/resources/application-shared.yml), [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |
| `APP_INTEGRATION_RABBITMQ_INBOUND_MAX_CONCURRENCY` | см. источник | [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |
| `APP_INTEGRATION_RABBITMQ_INBOUND_PREFETCH` | см. источник | [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |
| `APP_INTEGRATION_RABBITMQ_INBOUND_QUEUE` | см. источник | [java-bot/bot-core/src/main/resources/application-shared.yml](../../java-bot/bot-core/src/main/resources/application-shared.yml), [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |
| `APP_INTEGRATION_RABBITMQ_OUTBOUND_CONCURRENCY` | см. источник | [java-bot/bot-core/src/main/resources/application-shared.yml](../../java-bot/bot-core/src/main/resources/application-shared.yml) |
| `APP_INTEGRATION_RABBITMQ_OUTBOUND_DLQ` | см. источник | [java-bot/bot-core/src/main/resources/application-shared.yml](../../java-bot/bot-core/src/main/resources/application-shared.yml) |
| `APP_INTEGRATION_RABBITMQ_OUTBOUND_DLX` | см. источник | [java-bot/bot-core/src/main/resources/application-shared.yml](../../java-bot/bot-core/src/main/resources/application-shared.yml), [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |
| `APP_INTEGRATION_RABBITMQ_OUTBOUND_EXCHANGE` | см. источник | [java-bot/bot-core/src/main/resources/application-shared.yml](../../java-bot/bot-core/src/main/resources/application-shared.yml), [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |
| `APP_INTEGRATION_RABBITMQ_OUTBOUND_MAX_CONCURRENCY` | см. источник | [java-bot/bot-core/src/main/resources/application-shared.yml](../../java-bot/bot-core/src/main/resources/application-shared.yml) |
| `APP_INTEGRATION_RABBITMQ_OUTBOUND_PREFETCH` | см. источник | [java-bot/bot-core/src/main/resources/application-shared.yml](../../java-bot/bot-core/src/main/resources/application-shared.yml) |
| `APP_INTEGRATION_RABBITMQ_OUTBOUND_QUEUE` | см. источник | [java-bot/bot-core/src/main/resources/application-shared.yml](../../java-bot/bot-core/src/main/resources/application-shared.yml) |
| `APP_INTEGRATION_RABBITMQ_OUTBOUND_ROUTING_KEY` | см. источник | [java-bot/bot-core/src/main/resources/application-shared.yml](../../java-bot/bot-core/src/main/resources/application-shared.yml) |
| `APP_INTEGRATION_RABBITMQ_ROUTING_MAX` | см. источник | [java-bot/bot-core/src/main/resources/application-shared.yml](../../java-bot/bot-core/src/main/resources/application-shared.yml), [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |
| `APP_INTEGRATION_RABBITMQ_ROUTING_TELEGRAM` | см. источник | [java-bot/bot-core/src/main/resources/application-shared.yml](../../java-bot/bot-core/src/main/resources/application-shared.yml), [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |
| `APP_INTEGRATION_RABBITMQ_ROUTING_TICKET_CREATED` | см. источник | [java-bot/bot-core/src/main/resources/application-shared.yml](../../java-bot/bot-core/src/main/resources/application-shared.yml), [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |
| `APP_INTEGRATION_RABBITMQ_ROUTING_VK` | см. источник | [java-bot/bot-core/src/main/resources/application-shared.yml](../../java-bot/bot-core/src/main/resources/application-shared.yml), [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |
| `APP_INTEGRATION_RABBITMQ_TICKET_CREATED_CONCURRENCY` | см. источник | [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |
| `APP_INTEGRATION_RABBITMQ_TICKET_CREATED_DLQ` | см. источник | [java-bot/bot-core/src/main/resources/application-shared.yml](../../java-bot/bot-core/src/main/resources/application-shared.yml), [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |
| `APP_INTEGRATION_RABBITMQ_TICKET_CREATED_MAX_CONCURRENCY` | см. источник | [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |
| `APP_INTEGRATION_RABBITMQ_TICKET_CREATED_PREFETCH` | см. источник | [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |
| `APP_INTEGRATION_RABBITMQ_TICKET_CREATED_QUEUE` | см. источник | [java-bot/bot-core/src/main/resources/application-shared.yml](../../java-bot/bot-core/src/main/resources/application-shared.yml), [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |
| `APP_INTEGRATION_TRANSPORT_MODE` | `rabbitmq` | [.env.example](../../.env.example), [java-bot/bot-core/src/main/resources/application-shared.yml](../../java-bot/bot-core/src/main/resources/application-shared.yml), [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |
| `APP_INTERNAL_BOT_API_IDEMPOTENCY_INFLIGHT_TTL` | см. источник | [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |
| `APP_INTERNAL_BOT_API_IDEMPOTENCY_TTL` | см. источник | [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |
| `APP_INTERNAL_BOT_API_REQUEST_TIMESTAMP_SKEW` | см. источник | [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |
| `APP_INTERNAL_BOT_API_REQUIRE_REQUEST_SIGNATURE` | `true` | [.env.example](../../.env.example), [docker-compose.production-contour.yml](../../docker-compose.production-contour.yml), [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |
| `APP_INTERNAL_BOT_API_SIGNATURE_SECRET` | закрытое значение | [.env.example](../../.env.example), [docker-compose.production-contour.yml](../../docker-compose.production-contour.yml), [docker-compose.production-legacy-bots.yml](../../docker-compose.production-legacy-bots.yml), [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |
| `APP_INTERNAL_BOT_API_TOKEN` | закрытое значение | [.env.example](../../.env.example), [docker-compose.production-contour.yml](../../docker-compose.production-contour.yml), [docker-compose.production-legacy-bots.yml](../../docker-compose.production-legacy-bots.yml), [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |
| `APP_MULTIBUSINESS_FOUNDATION_ENABLED` | `false` | [.env.example](../../.env.example), [docker-compose.production-contour.yml](../../docker-compose.production-contour.yml), [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |
| `APP_MULTIBUSINESS_GENERAL_CHANNEL_RESOLUTION` | `false` | [.env.example](../../.env.example), [docker-compose.production-contour.yml](../../docker-compose.production-contour.yml), [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |
| `APP_MULTIBUSINESS_GENERAL_TICKET_QUEUE` | `false` | [.env.example](../../.env.example), [docker-compose.production-contour.yml](../../docker-compose.production-contour.yml), [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |
| `APP_MULTIBUSINESS_MANUAL_TICKET_CREATION` | `false` | [.env.example](../../.env.example), [docker-compose.production-contour.yml](../../docker-compose.production-contour.yml), [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |
| `APP_MULTIBUSINESS_SHARED_CHANNEL_RESOLUTION` | `false` | [.env.example](../../.env.example), [docker-compose.production-contour.yml](../../docker-compose.production-contour.yml), [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |
| `APP_MULTIBUSINESS_STRICT_READ_SCOPE` | `false` | [.env.example](../../.env.example), [docker-compose.production-contour.yml](../../docker-compose.production-contour.yml), [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |
| `APP_MULTIBUSINESS_TICKET_WRITE_REQUIRES_BUSINESS` | `false` | [.env.example](../../.env.example), [docker-compose.production-contour.yml](../../docker-compose.production-contour.yml), [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |
| `APP_MULTIBUSINESS_UI_SELECTOR` | `false` | [.env.example](../../.env.example), [docker-compose.production-contour.yml](../../docker-compose.production-contour.yml), [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |
| `APP_PANEL_BIND_HOST` | `127.0.0.1` | [.env.example](../../.env.example), [docker-compose.production-contour.yml](../../docker-compose.production-contour.yml) |
| `APP_PANEL_INTERNAL_API_BASE_URL` | см. источник | [java-bot/bot-core/src/main/resources/application-shared.yml](../../java-bot/bot-core/src/main/resources/application-shared.yml) |
| `APP_PANEL_INTERNAL_API_REQUEST_SIGNING_ENABLED` | см. источник | [java-bot/bot-core/src/main/resources/application-shared.yml](../../java-bot/bot-core/src/main/resources/application-shared.yml) |
| `APP_PANEL_INTERNAL_API_REQUEST_TIMEOUT` | см. источник | [java-bot/bot-core/src/main/resources/application-shared.yml](../../java-bot/bot-core/src/main/resources/application-shared.yml) |
| `APP_PANEL_INTERNAL_API_RETRY_ATTEMPTS` | см. источник | [java-bot/bot-core/src/main/resources/application-shared.yml](../../java-bot/bot-core/src/main/resources/application-shared.yml) |
| `APP_PANEL_INTERNAL_API_RETRY_BACKOFF` | см. источник | [java-bot/bot-core/src/main/resources/application-shared.yml](../../java-bot/bot-core/src/main/resources/application-shared.yml) |
| `APP_PANEL_INTERNAL_API_SIGNATURE_SECRET` | закрытое значение | [java-bot/bot-core/src/main/resources/application-shared.yml](../../java-bot/bot-core/src/main/resources/application-shared.yml) |
| `APP_PANEL_INTERNAL_API_TOKEN` | закрытое значение | [java-bot/bot-core/src/main/resources/application-shared.yml](../../java-bot/bot-core/src/main/resources/application-shared.yml) |
| `APP_PANEL_LOG_DIR` | `../logs` | [.env.example](../../.env.example), [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |
| `APP_PANEL_LOG_PATH` | см. источник | [docker/panel-entrypoint.sh](../../docker/panel-entrypoint.sh), [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |
| `APP_PANEL_WEB_DB_MAX_POOL_SIZE` | см. источник | [docker-compose.production-contour.yml](../../docker-compose.production-contour.yml) |
| `APP_POSTGRES_BIND_HOST` | `127.0.0.1` | [.env.example](../../.env.example), [docker-compose.production-contour.yml](../../docker-compose.production-contour.yml) |
| `APP_POSTGRES_LOG_LOCK_WAITS` | `on` | [.env.example](../../.env.example), [docker-compose.production-contour.yml](../../docker-compose.production-contour.yml) |
| `APP_POSTGRES_LOG_MIN_DURATION_STATEMENT` | `500ms` | [.env.example](../../.env.example), [docker-compose.production-contour.yml](../../docker-compose.production-contour.yml) |
| `APP_POSTGRES_MAX_CONNECTIONS` | `550` | [.env.example](../../.env.example), [docker-compose.production-contour.yml](../../docker-compose.production-contour.yml) |
| `APP_POSTGRES_POOL_MAX_SIZE` | `6` | [.env.example](../../.env.example), [docker-compose.production-contour.yml](../../docker-compose.production-contour.yml) |
| `APP_POSTGRES_PORT` | `5432` | [.env.example](../../.env.example), [docker-compose.local-postgres.yml](../../docker-compose.local-postgres.yml), [docker-compose.production-contour.yml](../../docker-compose.production-contour.yml) |
| `APP_POSTGRES_STAT_STATEMENTS_TRACK` | `top` | [.env.example](../../.env.example), [docker-compose.production-contour.yml](../../docker-compose.production-contour.yml) |
| `APP_RABBITMQ_AMQP_BIND_HOST` | `127.0.0.1` | [.env.example](../../.env.example), [docker-compose.production-contour.yml](../../docker-compose.production-contour.yml) |
| `APP_RABBITMQ_AMQP_PORT` | `5672` | [.env.example](../../.env.example), [docker-compose.local-postgres.yml](../../docker-compose.local-postgres.yml), [docker-compose.production-contour.yml](../../docker-compose.production-contour.yml), [java-bot/bot-core/src/main/resources/application-shared.yml](../../java-bot/bot-core/src/main/resources/application-shared.yml), [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |
| `APP_RABBITMQ_HTTP_BIND_HOST` | `127.0.0.1` | [.env.example](../../.env.example), [docker-compose.production-contour.yml](../../docker-compose.production-contour.yml) |
| `APP_RABBITMQ_HTTP_PORT` | `15672` | [.env.example](../../.env.example), [docker-compose.local-postgres.yml](../../docker-compose.local-postgres.yml), [docker-compose.production-contour.yml](../../docker-compose.production-contour.yml), [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |
| `APP_REDIS_BIND_HOST` | `127.0.0.1` | [.env.example](../../.env.example), [docker-compose.production-contour.yml](../../docker-compose.production-contour.yml) |
| `APP_REDIS_PORT` | `6379` | [.env.example](../../.env.example), [docker-compose.production-contour.yml](../../docker-compose.production-contour.yml), [java-bot/bot-core/src/main/resources/application-shared.yml](../../java-bot/bot-core/src/main/resources/application-shared.yml) |
| `APP_REGISTRATION_NOTICES_PROTOCOL_V2_ENABLED` | `false` | [.env.example](../../.env.example), [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |
| `APP_RUNTIME_EXIT_AFTER_MIGRATION` | `false` | [.env.example](../../.env.example), [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |
| `APP_RUNTIME_ROLE` | `all` | [.env.example](../../.env.example), [docker/panel-entrypoint.sh](../../docker/panel-entrypoint.sh), [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |
| `APP_SECURITY_BOOTSTRAP_ADMIN_PASSWORD` | закрытое значение | [.env.example](../../.env.example), [docker-compose.production-contour.yml](../../docker-compose.production-contour.yml), [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |
| `APP_SECURITY_BOOTSTRAP_ADMIN_USERNAME` | пусто | [.env.example](../../.env.example), [docker-compose.production-contour.yml](../../docker-compose.production-contour.yml), [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |
| `APP_SECURITY_REMEMBER_ME_KEY` | закрытое значение | [.env.example](../../.env.example), [docker-compose.production-contour.yml](../../docker-compose.production-contour.yml), [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |
| `APP_STORAGE_ATTACHMENTS` | `../attachments` | [.env.example](../../.env.example), [java-bot/bot-core/src/main/java/com/example/supportbot/config/SupportBotCoreConfiguration.java](../../java-bot/bot-core/src/main/java/com/example/supportbot/config/SupportBotCoreConfiguration.java), [java-bot/bot-core/src/main/resources/application-shared.yml](../../java-bot/bot-core/src/main/resources/application-shared.yml), [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |
| `APP_STORAGE_AVATARS` | `../attachments/avatars` | [.env.example](../../.env.example), [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |
| `APP_STORAGE_KB` | см. источник | [java-bot/bot-core/src/main/resources/application-shared.yml](../../java-bot/bot-core/src/main/resources/application-shared.yml) |
| `APP_STORAGE_KNOWLEDGE_BASE` | `../attachments/knowledge_base` | [.env.example](../../.env.example), [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |
| `APP_STORAGE_OBJECT_ACCESS_KEY` | закрытое значение | [.env.example](../../.env.example), [docker-compose.production-backup.yml](../../docker-compose.production-backup.yml), [docker-compose.production-contour.yml](../../docker-compose.production-contour.yml), [docker-compose.production-legacy-bots.yml](../../docker-compose.production-legacy-bots.yml), [docker/backup/minio-backup.sh](../../docker/backup/minio-backup.sh), [java-bot/bot-core/src/main/resources/application-shared.yml](../../java-bot/bot-core/src/main/resources/application-shared.yml), [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |
| `APP_STORAGE_OBJECT_BIND_HOST` | `127.0.0.1` | [.env.example](../../.env.example), [docker-compose.production-contour.yml](../../docker-compose.production-contour.yml) |
| `APP_STORAGE_OBJECT_BUCKET` | `iguana` | [.env.example](../../.env.example), [docker-compose.production-backup.yml](../../docker-compose.production-backup.yml), [docker-compose.production-contour.yml](../../docker-compose.production-contour.yml), [docker-compose.production-legacy-bots.yml](../../docker-compose.production-legacy-bots.yml), [docker/backup/minio-backup.sh](../../docker/backup/minio-backup.sh), [java-bot/bot-core/src/main/resources/application-shared.yml](../../java-bot/bot-core/src/main/resources/application-shared.yml), [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |
| `APP_STORAGE_OBJECT_CONSOLE_BIND_HOST` | `127.0.0.1` | [.env.example](../../.env.example), [docker-compose.production-contour.yml](../../docker-compose.production-contour.yml) |
| `APP_STORAGE_OBJECT_CONSOLE_PORT` | см. источник | [docker-compose.production-contour.yml](../../docker-compose.production-contour.yml) |
| `APP_STORAGE_OBJECT_ENDPOINT` | см. источник | [java-bot/bot-core/src/main/resources/application-shared.yml](../../java-bot/bot-core/src/main/resources/application-shared.yml), [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |
| `APP_STORAGE_OBJECT_KEY_PREFIX` | `iguana` | [.env.example](../../.env.example), [docker-compose.production-contour.yml](../../docker-compose.production-contour.yml), [docker-compose.production-legacy-bots.yml](../../docker-compose.production-legacy-bots.yml), [java-bot/bot-core/src/main/resources/application-shared.yml](../../java-bot/bot-core/src/main/resources/application-shared.yml), [scripts/docker-production-client-avatar-cutover-audit.ps1](../../scripts/docker-production-client-avatar-cutover-audit.ps1), [scripts/docker-production-storage-backfill.ps1](../../scripts/docker-production-storage-backfill.ps1), [scripts/docker-production-storage-cutover-audit.ps1](../../scripts/docker-production-storage-cutover-audit.ps1), [scripts/docker-production-storage-repair-mappings.ps1](../../scripts/docker-production-storage-repair-mappings.ps1), [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |
| `APP_STORAGE_OBJECT_LEGACY_LOCAL_FALLBACK_ENABLED` | `true` | [.env.example](../../.env.example), [docker-compose.production-contour.yml](../../docker-compose.production-contour.yml) |
| `APP_STORAGE_OBJECT_MODE` | `s3` | [.env.example](../../.env.example), [java-bot/bot-core/src/main/resources/application-shared.yml](../../java-bot/bot-core/src/main/resources/application-shared.yml), [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |
| `APP_STORAGE_OBJECT_PATH_STYLE_ACCESS` | см. источник | [java-bot/bot-core/src/main/resources/application-shared.yml](../../java-bot/bot-core/src/main/resources/application-shared.yml), [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |
| `APP_STORAGE_OBJECT_PORT` | см. источник | [docker-compose.production-contour.yml](../../docker-compose.production-contour.yml) |
| `APP_STORAGE_OBJECT_REGION` | `us-east-1` | [.env.example](../../.env.example), [docker-compose.production-contour.yml](../../docker-compose.production-contour.yml), [docker-compose.production-legacy-bots.yml](../../docker-compose.production-legacy-bots.yml), [java-bot/bot-core/src/main/resources/application-shared.yml](../../java-bot/bot-core/src/main/resources/application-shared.yml), [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |
| `APP_STORAGE_OBJECT_REQUIRED_FOR_POSTGRESQL` | `false`; `true` | [.env.example](../../.env.example), [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |
| `APP_STORAGE_OBJECT_SECRET_KEY` | закрытое значение | [.env.example](../../.env.example), [docker-compose.production-backup.yml](../../docker-compose.production-backup.yml), [docker-compose.production-contour.yml](../../docker-compose.production-contour.yml), [docker-compose.production-legacy-bots.yml](../../docker-compose.production-legacy-bots.yml), [docker/backup/minio-backup.sh](../../docker/backup/minio-backup.sh), [java-bot/bot-core/src/main/resources/application-shared.yml](../../java-bot/bot-core/src/main/resources/application-shared.yml), [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |
| `APP_STORAGE_PASSPORT_PHOTOS` | см. источник | [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |
| `APP_STORAGE_WEBFORMS` | `../attachments/forms` | [.env.example](../../.env.example), [java-bot/bot-core/src/main/resources/application-shared.yml](../../java-bot/bot-core/src/main/resources/application-shared.yml) |
| `APP_UI_EVENT_FANOUT_CHANNEL` | `iguana:ui-events:v1` | [.env.example](../../.env.example), [docker-compose.production-contour.yml](../../docker-compose.production-contour.yml), [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |
| `APP_UI_EVENT_FANOUT_MODE` | `auto` | [.env.example](../../.env.example), [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |

## BACKUP

| Переменная | Пример из шаблона | Источники |
| --- | --- | --- |
| `BACKUP_COMPONENTS` | см. источник | [scripts/docker-production-backup.sh](../../scripts/docker-production-backup.sh) |
| `BACKUP_COMPOSE` | см. источник | [scripts/docker-production-backup.sh](../../scripts/docker-production-backup.sh) |
| `BACKUP_COMPOSE_FILE` | см. источник | [scripts/docker-production-down.sh](../../scripts/docker-production-down.sh), [scripts/docker-production-up.sh](../../scripts/docker-production-up.sh) |
| `BACKUP_CONFIG_LIB` | см. источник | [scripts/docker-production-backup.sh](../../scripts/docker-production-backup.sh), [scripts/docker-production-down.sh](../../scripts/docker-production-down.sh), [scripts/docker-production-up.sh](../../scripts/docker-production-up.sh) |
| `BACKUP_DIR` | см. источник | [scripts/docker-production-credential-migration-apply.sh](../../scripts/docker-production-credential-migration-apply.sh) |

## BASE

| Переменная | Пример из шаблона | Источники |
| --- | --- | --- |
| `BASE_COMPOSE` | см. источник | [scripts/docker-production-backup.sh](../../scripts/docker-production-backup.sh) |

## BOOTSTRAP

| Переменная | Пример из шаблона | Источники |
| --- | --- | --- |
| `BOOTSTRAP_MODE` | см. источник | [scripts/bootstrap-first-run.sh](../../scripts/bootstrap-first-run.sh) |

## CHECKED

| Переменная | Пример из шаблона | Источники |
| --- | --- | --- |
| `CHECKED_AT` | см. источник | [scripts/docker-production-credential-migration-status.sh](../../scripts/docker-production-credential-migration-status.sh) |

## COMPOSE

| Переменная | Пример из шаблона | Источники |
| --- | --- | --- |
| `COMPOSE_FILE` | см. источник | [scripts/bootstrap-first-run.sh](../../scripts/bootstrap-first-run.sh), [scripts/docker-production-down.sh](../../scripts/docker-production-down.sh), [scripts/docker-production-up.sh](../../scripts/docker-production-up.sh) |
| `COMPOSE_PROJECT_NAME` | см. источник | [docker-compose.production-backup.yml](../../docker-compose.production-backup.yml), [docker-compose.production-contour.yml](../../docker-compose.production-contour.yml), [docker-compose.production-legacy-bots.yml](../../docker-compose.production-legacy-bots.yml), [scripts/docker-production-legacy-bots.sh](../../scripts/docker-production-legacy-bots.sh) |

## DETACH

| Переменная | Пример из шаблона | Источники |
| --- | --- | --- |
| `DETACH_FROM_PARENT` | см. источник | [scripts/start-backup-policy-runner.sh](../../scripts/start-backup-policy-runner.sh) |

## DOCKER

| Переменная | Пример из шаблона | Источники |
| --- | --- | --- |
| `DOCKER_AVAILABLE` | см. источник | [scripts/bootstrap-first-run.sh](../../scripts/bootstrap-first-run.sh) |
| `DOCKER_HOST` | см. источник | [java-bot/bot-feedback-acceptance/run-max-media-acceptance.ps1](../../java-bot/bot-feedback-acceptance/run-max-media-acceptance.ps1) |

## EDGE

| Переменная | Пример из шаблона | Источники |
| --- | --- | --- |
| `EDGE_COMPOSE_FILE` | см. источник | [scripts/docker-production-down.sh](../../scripts/docker-production-down.sh), [scripts/docker-production-up.sh](../../scripts/docker-production-up.sh) |

## EFFECTIVE

| Переменная | Пример из шаблона | Источники |
| --- | --- | --- |
| `EFFECTIVE_MODE` | см. источник | [scripts/bootstrap-first-run.sh](../../scripts/bootstrap-first-run.sh) |
| `EFFECTIVE_PORT` | см. источник | [scripts/bootstrap-first-run.sh](../../scripts/bootstrap-first-run.sh) |
| `EFFECTIVE_RABBIT_AMQP_PORT` | см. источник | [scripts/bootstrap-first-run.sh](../../scripts/bootstrap-first-run.sh) |
| `EFFECTIVE_RABBIT_HTTP_PORT` | см. источник | [scripts/bootstrap-first-run.sh](../../scripts/bootstrap-first-run.sh) |
| `EFFECTIVE_TRANSPORT_MODE` | см. источник | [scripts/bootstrap-first-run.sh](../../scripts/bootstrap-first-run.sh) |

## ENV

| Переменная | Пример из шаблона | Источники |
| --- | --- | --- |
| `ENV_FILE` | см. источник | [scripts/bootstrap-first-run.sh](../../scripts/bootstrap-first-run.sh), [scripts/docker-production-backup.sh](../../scripts/docker-production-backup.sh), [scripts/docker-production-credential-migration-apply.sh](../../scripts/docker-production-credential-migration-apply.sh), [scripts/docker-production-credential-migration-status.sh](../../scripts/docker-production-credential-migration-status.sh), [scripts/docker-production-down.sh](../../scripts/docker-production-down.sh), [scripts/docker-production-legacy-bots.sh](../../scripts/docker-production-legacy-bots.sh), [scripts/docker-production-up.sh](../../scripts/docker-production-up.sh), [scripts/ensure-local-bootstrap-secrets.sh](../../scripts/ensure-local-bootstrap-secrets.sh) |

## ERR

| Переменная | Пример из шаблона | Источники |
| --- | --- | --- |
| `ERR_LOG` | см. источник | [scripts/start-backup-policy-runner.sh](../../scripts/start-backup-policy-runner.sh) |

## FILE

| Переменная | Пример из шаблона | Источники |
| --- | --- | --- |
| `FILE_BACKUP_COMPONENTS` | см. источник | [scripts/docker-production-backup.sh](../../scripts/docker-production-backup.sh) |
| `FILE_RESTORE_COMPONENTS` | см. источник | [scripts/docker-production-backup.sh](../../scripts/docker-production-backup.sh) |

## GROUP

| Переменная | Пример из шаблона | Источники |
| --- | --- | --- |
| `GROUP_CHAT_ID` | см. источник | [docker-compose.production-legacy-bots.yml](../../docker-compose.production-legacy-bots.yml), [java-bot/bot-core/src/main/resources/application-shared.yml](../../java-bot/bot-core/src/main/resources/application-shared.yml) |

## HEALTH

| Переменная | Пример из шаблона | Источники |
| --- | --- | --- |
| `HEALTH_TIMEOUT_SECONDS` | см. источник | [scripts/docker-production-credential-migration-apply.sh](../../scripts/docker-production-credential-migration-apply.sh) |

## IDLE

| Переменная | Пример из шаблона | Источники |
| --- | --- | --- |
| `IDLE_SECONDS` | см. источник | [scripts/run-backup-policy.sh](../../scripts/run-backup-policy.sh), [scripts/start-backup-policy-runner.sh](../../scripts/start-backup-policy-runner.sh) |

## IGUANA

| Переменная | Пример из шаблона | Источники |
| --- | --- | --- |
| `IGUANA_ALERTMANAGER_BIND_HOST` | `127.0.0.1` | [.env.example](../../.env.example), [docker-compose.production-observability.yml](../../docker-compose.production-observability.yml) |
| `IGUANA_ALERTMANAGER_PORT` | `9093` | [.env.example](../../.env.example), [docker-compose.production-observability.yml](../../docker-compose.production-observability.yml) |
| `IGUANA_ALLOY_BIND_HOST` | `127.0.0.1` | [.env.example](../../.env.example), [docker-compose.production-observability.yml](../../docker-compose.production-observability.yml) |
| `IGUANA_ALLOY_PORT` | `12345` | [.env.example](../../.env.example), [docker-compose.production-observability.yml](../../docker-compose.production-observability.yml) |
| `IGUANA_ATTACHMENTS_DIR` | `./attachments` | [.env.example](../../.env.example), [docker-compose.production-contour.yml](../../docker-compose.production-contour.yml), [docker-compose.production-legacy-bots.yml](../../docker-compose.production-legacy-bots.yml) |
| `IGUANA_BACKUP_ARCHIVE_FORMAT` | `tar.gz` | [.env.example](../../.env.example) |
| `IGUANA_BACKUP_COMPONENTS` | см. источник | [docker-compose.production-backup.yml](../../docker-compose.production-backup.yml), [docker/backup/files-backup.sh](../../docker/backup/files-backup.sh) |
| `IGUANA_BACKUP_CRITICAL_ENABLED` | `false` | [.env.example](../../.env.example) |
| `IGUANA_BACKUP_CRITICAL_FREQUENCY` | `daily` | [.env.example](../../.env.example) |
| `IGUANA_BACKUP_CRITICAL_TIME` | `02:00` | [.env.example](../../.env.example) |
| `IGUANA_BACKUP_CRITICAL_WEEKDAY` | `MON` | [.env.example](../../.env.example) |
| `IGUANA_BACKUP_CUSTOM_COMPONENTS` | `postgres,minio,shared-config` | [.env.example](../../.env.example), [scripts/run-backup-policy.sh](../../scripts/run-backup-policy.sh) |
| `IGUANA_BACKUP_DESTINATION_DIR` | пусто | [.env.example](../../.env.example), [docker-compose.production-backup.yml](../../docker-compose.production-backup.yml) |
| `IGUANA_BACKUP_EXTERNAL_FAILURE_DOMAIN` | `false` | [.env.example](../../.env.example), [scripts/run-backup-policy.sh](../../scripts/run-backup-policy.sh) |
| `IGUANA_BACKUP_FULL_ENABLED` | `false` | [.env.example](../../.env.example) |
| `IGUANA_BACKUP_FULL_FREQUENCY` | `weekly` | [.env.example](../../.env.example) |
| `IGUANA_BACKUP_FULL_TIME` | `03:00` | [.env.example](../../.env.example) |
| `IGUANA_BACKUP_FULL_WEEKDAY` | `SUN` | [.env.example](../../.env.example) |
| `IGUANA_BACKUP_MANUAL_MODE` | `critical` | [.env.example](../../.env.example) |
| `IGUANA_BACKUP_MODE` | см. источник | [docker-compose.production-backup.yml](../../docker-compose.production-backup.yml), [docker/backup/files-backup.sh](../../docker/backup/files-backup.sh), [docker/backup/minio-backup.sh](../../docker/backup/minio-backup.sh), [docker/backup/postgres-backup.sh](../../docker/backup/postgres-backup.sh) |
| `IGUANA_BACKUP_RESTORE_COMPONENTS` | `postgres,minio,shared-config` | [.env.example](../../.env.example), [docker-compose.production-backup.yml](../../docker-compose.production-backup.yml), [docker/backup/files-restore-rehearsal.sh](../../docker/backup/files-restore-rehearsal.sh) |
| `IGUANA_BACKUP_RETENTION_DAYS` | `30` | [.env.example](../../.env.example), [docker-compose.production-backup.yml](../../docker-compose.production-backup.yml), [docker/backup/files-backup.sh](../../docker/backup/files-backup.sh), [docker/backup/postgres-backup.sh](../../docker/backup/postgres-backup.sh) |
| `IGUANA_BOOTSTRAP_DB_MODE` | `postgresql` | [.env.example](../../.env.example), [scripts/bootstrap-first-run.sh](../../scripts/bootstrap-first-run.sh), [scripts/preflight-windows.ps1](../../scripts/preflight-windows.ps1) |
| `IGUANA_BOOTSTRAP_INSTALL_DOCKER` | см. источник | [scripts/preflight-windows.ps1](../../scripts/preflight-windows.ps1) |
| `IGUANA_DOCKER_AUTO_CLEANUP` | `true` | [.env.example](../../.env.example) |
| `IGUANA_DOCKER_CLEANUP_INTERVAL_HOURS` | `168` | [.env.example](../../.env.example) |
| `IGUANA_DOCKER_IMAGE_RETENTION_HOURS` | `168` | [.env.example](../../.env.example) |
| `IGUANA_DOCKER_LOG_MAX_FILES` | `3` | [.env.example](../../.env.example), [docker-compose.local-postgres.yml](../../docker-compose.local-postgres.yml), [docker-compose.production-backup.yml](../../docker-compose.production-backup.yml), [docker-compose.production-contour.yml](../../docker-compose.production-contour.yml), [docker-compose.production-edge.yml](../../docker-compose.production-edge.yml), [docker-compose.production-legacy-bots.yml](../../docker-compose.production-legacy-bots.yml), [docker-compose.production-observability.yml](../../docker-compose.production-observability.yml) |
| `IGUANA_DOCKER_LOG_MAX_SIZE` | `10m` | [.env.example](../../.env.example), [docker-compose.local-postgres.yml](../../docker-compose.local-postgres.yml), [docker-compose.production-backup.yml](../../docker-compose.production-backup.yml), [docker-compose.production-contour.yml](../../docker-compose.production-contour.yml), [docker-compose.production-edge.yml](../../docker-compose.production-edge.yml), [docker-compose.production-legacy-bots.yml](../../docker-compose.production-legacy-bots.yml), [docker-compose.production-observability.yml](../../docker-compose.production-observability.yml) |
| `IGUANA_EDGE_CERTS_DIR` | `./deploy/nginx/certs` | [.env.example](../../.env.example), [docker-compose.production-edge.yml](../../docker-compose.production-edge.yml) |
| `IGUANA_EDGE_HTTPS_BIND_HOST` | `0.0.0.0` | [.env.example](../../.env.example), [docker-compose.production-edge.yml](../../docker-compose.production-edge.yml) |
| `IGUANA_EDGE_HTTPS_PORT` | `443` | [.env.example](../../.env.example), [docker-compose.production-edge.yml](../../docker-compose.production-edge.yml) |
| `IGUANA_EDGE_HTTP_BIND_HOST` | `0.0.0.0` | [.env.example](../../.env.example), [docker-compose.production-edge.yml](../../docker-compose.production-edge.yml) |
| `IGUANA_EDGE_HTTP_PORT` | `80` | [.env.example](../../.env.example), [docker-compose.production-edge.yml](../../docker-compose.production-edge.yml) |
| `IGUANA_EDGE_TLS_ENABLED` | `false` | [.env.example](../../.env.example), [docker-compose.production-edge.yml](../../docker-compose.production-edge.yml) |
| `IGUANA_GRAFANA_ADMIN_PASSWORD` | закрытое значение | [.env.example](../../.env.example), [docker-compose.production-observability.yml](../../docker-compose.production-observability.yml) |
| `IGUANA_GRAFANA_ADMIN_USER` | `admin` | [.env.example](../../.env.example), [docker-compose.production-observability.yml](../../docker-compose.production-observability.yml) |
| `IGUANA_GRAFANA_BIND_HOST` | `127.0.0.1` | [.env.example](../../.env.example), [docker-compose.production-observability.yml](../../docker-compose.production-observability.yml) |
| `IGUANA_GRAFANA_PORT` | `3000` | [.env.example](../../.env.example), [docker-compose.production-observability.yml](../../docker-compose.production-observability.yml) |
| `IGUANA_LOGS_DIR` | `./logs` | [.env.example](../../.env.example), [docker-compose.production-contour.yml](../../docker-compose.production-contour.yml), [docker-compose.production-legacy-bots.yml](../../docker-compose.production-legacy-bots.yml), [docker-compose.production-observability.yml](../../docker-compose.production-observability.yml) |
| `IGUANA_LOKI_BIND_HOST` | `127.0.0.1` | [.env.example](../../.env.example), [docker-compose.production-observability.yml](../../docker-compose.production-observability.yml) |
| `IGUANA_LOKI_PORT` | `3100` | [.env.example](../../.env.example), [docker-compose.production-observability.yml](../../docker-compose.production-observability.yml) |
| `IGUANA_MINIO_BACKUP_RETENTION_DAYS` | `14` | [.env.example](../../.env.example), [docker-compose.production-backup.yml](../../docker-compose.production-backup.yml), [docker/backup/minio-backup.sh](../../docker/backup/minio-backup.sh) |
| `IGUANA_MINIO_BACKUP_TOOLS_IMAGE` | `iguana-minio-backup-tools:local` | [.env.example](../../.env.example), [docker-compose.production-backup.yml](../../docker-compose.production-backup.yml) |
| `IGUANA_OPS_WORKER_REPLICAS` | `1` | [.env.example](../../.env.example) |
| `IGUANA_PANEL_IMAGE` | `iguana-panel:local` | [.env.example](../../.env.example), [docker-compose.production-contour.yml](../../docker-compose.production-contour.yml) |
| `IGUANA_PANEL_WEB_REPLICAS` | `1` | [.env.example](../../.env.example) |
| `IGUANA_POSTGRES_DB` | `iguana` | [.env.example](../../.env.example), [docker-compose.local-postgres.yml](../../docker-compose.local-postgres.yml), [docker-compose.production-backup.yml](../../docker-compose.production-backup.yml), [docker-compose.production-contour.yml](../../docker-compose.production-contour.yml), [docker-compose.production-legacy-bots.yml](../../docker-compose.production-legacy-bots.yml), [docker-compose.production-observability.yml](../../docker-compose.production-observability.yml) |
| `IGUANA_POSTGRES_PASSWORD` | закрытое значение | [.env.example](../../.env.example), [docker-compose.local-postgres.yml](../../docker-compose.local-postgres.yml), [docker-compose.production-backup.yml](../../docker-compose.production-backup.yml), [docker-compose.production-contour.yml](../../docker-compose.production-contour.yml), [docker-compose.production-legacy-bots.yml](../../docker-compose.production-legacy-bots.yml), [docker-compose.production-observability.yml](../../docker-compose.production-observability.yml) |
| `IGUANA_POSTGRES_USER` | `iguana` | [.env.example](../../.env.example), [docker-compose.local-postgres.yml](../../docker-compose.local-postgres.yml), [docker-compose.production-backup.yml](../../docker-compose.production-backup.yml), [docker-compose.production-contour.yml](../../docker-compose.production-contour.yml), [docker-compose.production-legacy-bots.yml](../../docker-compose.production-legacy-bots.yml), [docker-compose.production-observability.yml](../../docker-compose.production-observability.yml) |
| `IGUANA_PROMETHEUS_BIND_HOST` | `127.0.0.1` | [.env.example](../../.env.example), [docker-compose.production-observability.yml](../../docker-compose.production-observability.yml) |
| `IGUANA_PROMETHEUS_PORT` | `9090` | [.env.example](../../.env.example), [docker-compose.production-observability.yml](../../docker-compose.production-observability.yml) |
| `IGUANA_PROMETHEUS_RETENTION` | `30d` | [.env.example](../../.env.example), [docker-compose.production-observability.yml](../../docker-compose.production-observability.yml) |
| `IGUANA_PUBLIC_HOST` | `localhost` | [.env.example](../../.env.example), [docker-compose.production-edge.yml](../../docker-compose.production-edge.yml) |
| `IGUANA_RABBITMQ_PASSWORD` | закрытое значение | [.env.example](../../.env.example), [docker-compose.local-postgres.yml](../../docker-compose.local-postgres.yml), [docker-compose.production-contour.yml](../../docker-compose.production-contour.yml), [docker-compose.production-legacy-bots.yml](../../docker-compose.production-legacy-bots.yml) |
| `IGUANA_RABBITMQ_USER` | `iguana` | [.env.example](../../.env.example), [docker-compose.local-postgres.yml](../../docker-compose.local-postgres.yml), [docker-compose.production-contour.yml](../../docker-compose.production-contour.yml), [docker-compose.production-legacy-bots.yml](../../docker-compose.production-legacy-bots.yml) |
| `IGUANA_REDIS_PASSWORD` | закрытое значение | [.env.example](../../.env.example), [docker-compose.production-contour.yml](../../docker-compose.production-contour.yml), [docker-compose.production-legacy-bots.yml](../../docker-compose.production-legacy-bots.yml), [docker-compose.production-observability.yml](../../docker-compose.production-observability.yml) |
| `IGUANA_REPAIR_LOCAL_PATH` | см. источник | [scripts/internal/storage-repair-mapping.sh](../../scripts/internal/storage-repair-mapping.sh) |
| `IGUANA_SECRETS_DIR` | закрытое значение | [docker-compose.production-observability.yml](../../docker-compose.production-observability.yml), [scripts/ensure-alertmanager-ingestion-token.sh](../../scripts/ensure-alertmanager-ingestion-token.sh) |
| `IGUANA_SHARED_CONFIG_DIR` | `../iguana-runtime/tg_ref_b24_sup/shared-config` | [.env.example](../../.env.example), [docker-compose.production-backup.yml](../../docker-compose.production-backup.yml), [docker-compose.production-contour.yml](../../docker-compose.production-contour.yml), [docker-compose.production-legacy-bots.yml](../../docker-compose.production-legacy-bots.yml), [scripts/lib/backup-config.sh](../../scripts/lib/backup-config.sh) |

## JAVA

| Переменная | Пример из шаблона | Источники |
| --- | --- | --- |
| `JAVA_HOME` | см. источник | [java-bot/bot-feedback-acceptance/run-max-media-acceptance.ps1](../../java-bot/bot-feedback-acceptance/run-max-media-acceptance.ps1), [scripts/lib/java-home.sh](../../scripts/lib/java-home.sh), [scripts/resolve-java-home.ps1](../../scripts/resolve-java-home.ps1) |
| `JAVA_HOME_25` | см. источник | [scripts/lib/java-home.sh](../../scripts/lib/java-home.sh), [scripts/resolve-java-home.ps1](../../scripts/resolve-java-home.ps1) |
| `JAVA_OPTS` | см. источник | [docker/panel-entrypoint.sh](../../docker/panel-entrypoint.sh) |
| `JAVA_TOOL_OPTIONS` | см. источник | [java-bot/bot-max/run-redis-acceptance.ps1](../../java-bot/bot-max/run-redis-acceptance.ps1), [spring-panel/src/main/java/com/example/panel/service/IntegrationNetworkService.java](../../spring-panel/src/main/java/com/example/panel/service/IntegrationNetworkService.java) |

## LEGACY

| Переменная | Пример из шаблона | Источники |
| --- | --- | --- |
| `LEGACY_COMPOSE` | см. источник | [scripts/docker-production-legacy-bots.sh](../../scripts/docker-production-legacy-bots.sh) |

## MAIN

| Переменная | Пример из шаблона | Источники |
| --- | --- | --- |
| `MAIN_COMPOSE` | см. источник | [scripts/docker-production-legacy-bots.sh](../../scripts/docker-production-legacy-bots.sh) |

## MAVEN

| Переменная | Пример из шаблона | Источники |
| --- | --- | --- |
| `MAVEN_OPTS` | см. источник | [java-bot/bot-feedback-acceptance/run-max-media-acceptance.ps1](../../java-bot/bot-feedback-acceptance/run-max-media-acceptance.ps1), [java-bot/bot-max/run-redis-acceptance.ps1](../../java-bot/bot-max/run-redis-acceptance.ps1) |

## MAX

| Переменная | Пример из шаблона | Источники |
| --- | --- | --- |
| `MAX_BOT_BIND_HOST` | `127.0.0.1` | [.env.example](../../.env.example), [docker-compose.production-legacy-bots.yml](../../docker-compose.production-legacy-bots.yml) |
| `MAX_BOT_ENABLED` | см. источник | [java-bot/bot-core/src/main/resources/application-shared.yml](../../java-bot/bot-core/src/main/resources/application-shared.yml) |
| `MAX_BOT_HTTP_PORT` | см. источник | [docker-compose.production-legacy-bots.yml](../../docker-compose.production-legacy-bots.yml) |
| `MAX_BOT_TOKEN` | закрытое значение | [docker-compose.production-legacy-bots.yml](../../docker-compose.production-legacy-bots.yml), [java-bot/bot-core/src/main/resources/application-shared.yml](../../java-bot/bot-core/src/main/resources/application-shared.yml) |
| `MAX_CHANNEL_ID` | см. источник | [docker-compose.production-legacy-bots.yml](../../docker-compose.production-legacy-bots.yml), [java-bot/bot-core/src/main/resources/application-shared.yml](../../java-bot/bot-core/src/main/resources/application-shared.yml) |
| `MAX_SUPPORT_CHAT_ID` | см. источник | [docker-compose.production-legacy-bots.yml](../../docker-compose.production-legacy-bots.yml) |
| `MAX_WEBHOOK_SECRET` | закрытое значение | [docker-compose.production-legacy-bots.yml](../../docker-compose.production-legacy-bots.yml), [java-bot/bot-core/src/main/resources/application-shared.yml](../../java-bot/bot-core/src/main/resources/application-shared.yml) |

## MONITORING

| Переменная | Пример из шаблона | Источники |
| --- | --- | --- |
| `MONITORING_CREDENTIALS_MASTER_KEY` | закрытое значение | [.env.example](../../.env.example), [docker-compose.production-contour.yml](../../docker-compose.production-contour.yml) |

## NOTION

| Переменная | Пример из шаблона | Источники |
| --- | --- | --- |
| `NOTION_TOKEN` | закрытое значение | [.env.example](../../.env.example), [docker-compose.production-contour.yml](../../docker-compose.production-contour.yml), [spring-panel/src/main/java/com/example/panel/service/NotionTokenService.java](../../spring-panel/src/main/java/com/example/panel/service/NotionTokenService.java) |

## OBSERVABILITY

| Переменная | Пример из шаблона | Источники |
| --- | --- | --- |
| `OBSERVABILITY_COMPOSE_FILE` | см. источник | [scripts/docker-production-down.sh](../../scripts/docker-production-down.sh), [scripts/docker-production-up.sh](../../scripts/docker-production-up.sh) |

## OPENAI

| Переменная | Пример из шаблона | Источники |
| --- | --- | --- |
| `OPENAI_API_KEY` | закрытое значение | [spring-panel/src/main/java/com/example/panel/service/AiControlledLlmService.java](../../spring-panel/src/main/java/com/example/panel/service/AiControlledLlmService.java) |

## OUT

| Переменная | Пример из шаблона | Источники |
| --- | --- | --- |
| `OUT_LOG` | см. источник | [scripts/start-backup-policy-runner.sh](../../scripts/start-backup-policy-runner.sh) |

## PANEL

| Переменная | Пример из шаблона | Источники |
| --- | --- | --- |
| `PANEL_INCIDENT_ESCALATION_AGING_COOLDOWN_MINUTES` | см. источник | [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |
| `PANEL_INCIDENT_ESCALATION_AGING_THRESHOLD_MINUTES` | см. источник | [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |
| `PANEL_INCIDENT_ESCALATION_CRITICAL_COOLDOWN_MINUTES` | см. источник | [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |
| `PANEL_INCIDENT_ESCALATION_ENABLED` | см. источник | [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |
| `PANEL_INCIDENT_ESCALATION_FAILED_ROUTE_COOLDOWN_MINUTES` | см. источник | [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |
| `PANEL_INCIDENT_ESCALATION_INTERVAL_MS` | см. источник | [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |
| `PANEL_MONITORING_HISTORY_RETENTION_INITIAL_DELAY_MS` | см. источник | [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |
| `PANEL_MONITORING_HISTORY_RETENTION_INTERVAL_MS` | см. источник | [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |
| `PANEL_OBSERVABILITY_PRODUCTION_READINESS_INITIAL_DELAY_MS` | см. источник | [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |
| `PANEL_OBSERVABILITY_PRODUCTION_READINESS_REFRESH_INTERVAL_MS` | см. источник | [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |
| `PANEL_UI_EVENT_OUTBOX_WATCH_INTERVAL_MS` | см. источник | [docker-compose.production-contour.yml](../../docker-compose.production-contour.yml) |

## PARENT

| Переменная | Пример из шаблона | Источники |
| --- | --- | --- |
| `PARENT_PID` | см. источник | [scripts/run-backup-policy.sh](../../scripts/run-backup-policy.sh) |

## PID

| Переменная | Пример из шаблона | Источники |
| --- | --- | --- |
| `PID_FILE` | см. источник | [scripts/start-backup-policy-runner.sh](../../scripts/start-backup-policy-runner.sh), [scripts/stop-backup-policy-runner.sh](../../scripts/stop-backup-policy-runner.sh) |

## POSTGRES

| Переменная | Пример из шаблона | Источники |
| --- | --- | --- |
| `POSTGRES_PASSWORD` | закрытое значение | [spring-panel/src/main/resources/application-postgres.yml](../../spring-panel/src/main/resources/application-postgres.yml) |
| `POSTGRES_URL` | см. источник | [spring-panel/src/main/resources/application-postgres.yml](../../spring-panel/src/main/resources/application-postgres.yml) |
| `POSTGRES_USER` | см. источник | [spring-panel/src/main/resources/application-postgres.yml](../../spring-panel/src/main/resources/application-postgres.yml) |

## PROJECT

| Переменная | Пример из шаблона | Источники |
| --- | --- | --- |
| `PROJECT_NAME` | см. источник | [scripts/docker-production-credential-migration-apply.sh](../../scripts/docker-production-credential-migration-apply.sh), [scripts/docker-production-credential-migration-status.sh](../../scripts/docker-production-credential-migration-status.sh), [scripts/docker-production-legacy-bots.sh](../../scripts/docker-production-legacy-bots.sh) |

## QUESTIONNAIRE

| Переменная | Пример из шаблона | Источники |
| --- | --- | --- |
| `QUESTIONNAIRE_REDIS_CONTAINER_ID` | см. источник | [java-bot/bot-max/run-redis-acceptance.ps1](../../java-bot/bot-max/run-redis-acceptance.ps1) |
| `QUESTIONNAIRE_REDIS_IMAGE_ID` | см. источник | [java-bot/bot-max/run-redis-acceptance.ps1](../../java-bot/bot-max/run-redis-acceptance.ps1) |
| `QUESTIONNAIRE_REDIS_OWNER` | см. источник | [java-bot/bot-max/run-redis-acceptance.ps1](../../java-bot/bot-max/run-redis-acceptance.ps1) |
| `QUESTIONNAIRE_REDIS_PASSWORD` | закрытое значение | [java-bot/bot-max/run-redis-acceptance.ps1](../../java-bot/bot-max/run-redis-acceptance.ps1) |
| `QUESTIONNAIRE_REDIS_PORT` | см. источник | [java-bot/bot-max/run-redis-acceptance.ps1](../../java-bot/bot-max/run-redis-acceptance.ps1) |

## REMOVE

| Переменная | Пример из шаблона | Источники |
| --- | --- | --- |
| `REMOVE_VOLUMES` | см. источник | [scripts/docker-production-down.sh](../../scripts/docker-production-down.sh) |

## REPO

| Переменная | Пример из шаблона | Источники |
| --- | --- | --- |
| `REPO_ROOT` | см. источник | [scripts/bootstrap-first-run.sh](../../scripts/bootstrap-first-run.sh), [scripts/docker-production-backup.sh](../../scripts/docker-production-backup.sh), [scripts/docker-production-credential-migration-apply.sh](../../scripts/docker-production-credential-migration-apply.sh), [scripts/docker-production-credential-migration-status.sh](../../scripts/docker-production-credential-migration-status.sh), [scripts/docker-production-down.sh](../../scripts/docker-production-down.sh), [scripts/docker-production-legacy-bots.sh](../../scripts/docker-production-legacy-bots.sh), [scripts/docker-production-up.sh](../../scripts/docker-production-up.sh), [scripts/ensure-alertmanager-ingestion-token.sh](../../scripts/ensure-alertmanager-ingestion-token.sh), [scripts/run-backup-policy.sh](../../scripts/run-backup-policy.sh), [scripts/start-backup-policy-runner.sh](../../scripts/start-backup-policy-runner.sh), [scripts/stop-backup-policy-runner.sh](../../scripts/stop-backup-policy-runner.sh) |

## RESTORE

| Переменная | Пример из шаблона | Источники |
| --- | --- | --- |
| `RESTORE_COMPONENTS` | см. источник | [scripts/docker-production-backup.sh](../../scripts/docker-production-backup.sh) |

## RETENTION

| Переменная | Пример из шаблона | Источники |
| --- | --- | --- |
| `RETENTION_HOURS` | см. источник | [scripts/docker-maintenance.sh](../../scripts/docker-maintenance.sh) |

## RUNNER

| Переменная | Пример из шаблона | Источники |
| --- | --- | --- |
| `RUNNER_STARTED_BEFORE_COMPOSE` | см. источник | [scripts/docker-production-up.sh](../../scripts/docker-production-up.sh) |
| `RUNNER_STARTER` | см. источник | [scripts/docker-production-up.sh](../../scripts/docker-production-up.sh) |
| `RUNNER_STOPPER` | см. источник | [scripts/docker-production-down.sh](../../scripts/docker-production-down.sh), [scripts/docker-production-up.sh](../../scripts/docker-production-up.sh) |

## SCRIPT

| Переменная | Пример из шаблона | Источники |
| --- | --- | --- |
| `SCRIPT_DIR` | см. источник | [scripts/bootstrap-first-run.sh](../../scripts/bootstrap-first-run.sh), [scripts/docker-production-backup.sh](../../scripts/docker-production-backup.sh), [scripts/docker-production-credential-migration-apply.sh](../../scripts/docker-production-credential-migration-apply.sh), [scripts/docker-production-credential-migration-status.sh](../../scripts/docker-production-credential-migration-status.sh), [scripts/docker-production-down.sh](../../scripts/docker-production-down.sh), [scripts/docker-production-legacy-bots.sh](../../scripts/docker-production-legacy-bots.sh), [scripts/docker-production-up.sh](../../scripts/docker-production-up.sh), [scripts/ensure-alertmanager-ingestion-token.sh](../../scripts/ensure-alertmanager-ingestion-token.sh), [scripts/install-backup-policy-runner.sh](../../scripts/install-backup-policy-runner.sh), [scripts/run-backup-policy.sh](../../scripts/run-backup-policy.sh), [scripts/start-backup-policy-runner.sh](../../scripts/start-backup-policy-runner.sh), [scripts/stop-backup-policy-runner.sh](../../scripts/stop-backup-policy-runner.sh) |
| `SCRIPT_PATH` | см. источник | [scripts/docker-production-credential-migration-apply.sh](../../scripts/docker-production-credential-migration-apply.sh) |

## SECRETS

| Переменная | Пример из шаблона | Источники |
| --- | --- | --- |
| `SECRETS_DIR` | закрытое значение | [scripts/ensure-alertmanager-ingestion-token.sh](../../scripts/ensure-alertmanager-ingestion-token.sh) |

## SERVICE

| Переменная | Пример из шаблона | Источники |
| --- | --- | --- |
| `SERVICE_NAME` | см. источник | [scripts/docker-production-legacy-bots.sh](../../scripts/docker-production-legacy-bots.sh) |

## SHARED

| Переменная | Пример из шаблона | Источники |
| --- | --- | --- |
| `SHARED_CONFIG_RUNTIME` | см. источник | [scripts/docker-production-up.sh](../../scripts/docker-production-up.sh) |

## SKIP

| Переменная | Пример из шаблона | Источники |
| --- | --- | --- |
| `SKIP_DOCKER` | см. источник | [scripts/bootstrap-first-run.sh](../../scripts/bootstrap-first-run.sh) |

## SPRING

| Переменная | Пример из шаблона | Источники |
| --- | --- | --- |
| `SPRING_DATASOURCE_PASSWORD` | закрытое значение | [.env.example](../../.env.example) |
| `SPRING_DATASOURCE_URL` | `jdbc:postgresql://localhost:5432/iguana` | [.env.example](../../.env.example) |
| `SPRING_DATASOURCE_USERNAME` | `iguana` | [.env.example](../../.env.example) |
| `SPRING_DATA_REDIS_HOST` | см. источник | [java-bot/bot-core/src/main/resources/application-shared.yml](../../java-bot/bot-core/src/main/resources/application-shared.yml) |
| `SPRING_DATA_REDIS_PASSWORD` | закрытое значение | [java-bot/bot-core/src/main/resources/application-shared.yml](../../java-bot/bot-core/src/main/resources/application-shared.yml) |
| `SPRING_DATA_REDIS_PORT` | см. источник | [java-bot/bot-core/src/main/resources/application-shared.yml](../../java-bot/bot-core/src/main/resources/application-shared.yml) |
| `SPRING_RABBITMQ_HOST` | `localhost` | [.env.example](../../.env.example), [java-bot/bot-core/src/main/resources/application-shared.yml](../../java-bot/bot-core/src/main/resources/application-shared.yml), [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |
| `SPRING_RABBITMQ_PASSWORD` | закрытое значение | [.env.example](../../.env.example), [java-bot/bot-core/src/main/resources/application-shared.yml](../../java-bot/bot-core/src/main/resources/application-shared.yml), [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |
| `SPRING_RABBITMQ_PORT` | `5672` | [.env.example](../../.env.example), [java-bot/bot-core/src/main/resources/application-shared.yml](../../java-bot/bot-core/src/main/resources/application-shared.yml), [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |
| `SPRING_RABBITMQ_USERNAME` | `iguana` | [.env.example](../../.env.example), [java-bot/bot-core/src/main/resources/application-shared.yml](../../java-bot/bot-core/src/main/resources/application-shared.yml), [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |
| `SPRING_RABBITMQ_VHOST` | см. источник | [java-bot/bot-core/src/main/resources/application-shared.yml](../../java-bot/bot-core/src/main/resources/application-shared.yml), [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |
| `SPRING_REDIS_HOST` | см. источник | [java-bot/bot-core/src/main/resources/application-shared.yml](../../java-bot/bot-core/src/main/resources/application-shared.yml) |
| `SPRING_REDIS_PASSWORD` | закрытое значение | [java-bot/bot-core/src/main/resources/application-shared.yml](../../java-bot/bot-core/src/main/resources/application-shared.yml) |
| `SPRING_REDIS_PORT` | см. источник | [java-bot/bot-core/src/main/resources/application-shared.yml](../../java-bot/bot-core/src/main/resources/application-shared.yml) |

## SQL

| Переменная | Пример из шаблона | Источники |
| --- | --- | --- |
| `SQL_INIT_MODE` | см. источник | [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |

## TARGET

| Переменная | Пример из шаблона | Источники |
| --- | --- | --- |
| `TARGET_ACCESS_KEY` | закрытое значение | [scripts/docker-production-credential-migration-apply.sh](../../scripts/docker-production-credential-migration-apply.sh) |
| `TARGET_PASSWORD` | закрытое значение | [scripts/docker-production-credential-migration-apply.sh](../../scripts/docker-production-credential-migration-apply.sh) |
| `TARGET_SECRET_KEY` | закрытое значение | [scripts/docker-production-credential-migration-apply.sh](../../scripts/docker-production-credential-migration-apply.sh) |

## TELEGRAM

| Переменная | Пример из шаблона | Источники |
| --- | --- | --- |
| `TELEGRAM_BOT_TOKEN` | закрытое значение | [docker-compose.production-legacy-bots.yml](../../docker-compose.production-legacy-bots.yml), [java-bot/bot-core/src/main/resources/application-shared.yml](../../java-bot/bot-core/src/main/resources/application-shared.yml) |
| `TELEGRAM_BOT_USERNAME` | см. источник | [docker-compose.production-legacy-bots.yml](../../docker-compose.production-legacy-bots.yml), [java-bot/bot-core/src/main/resources/application-shared.yml](../../java-bot/bot-core/src/main/resources/application-shared.yml) |

## TOKEN

| Переменная | Пример из шаблона | Источники |
| --- | --- | --- |
| `TOKEN_PATH` | см. источник | [scripts/ensure-alertmanager-ingestion-token.sh](../../scripts/ensure-alertmanager-ingestion-token.sh) |

## VALIDATE

| Переменная | Пример из шаблона | Источники |
| --- | --- | --- |
| `VALIDATE_ONLY` | см. источник | [scripts/bootstrap-first-run.sh](../../scripts/bootstrap-first-run.sh), [scripts/docker-production-backup.sh](../../scripts/docker-production-backup.sh), [scripts/docker-production-down.sh](../../scripts/docker-production-down.sh), [scripts/docker-production-up.sh](../../scripts/docker-production-up.sh) |

## VK

| Переменная | Пример из шаблона | Источники |
| --- | --- | --- |
| `VK_BOT_BIND_HOST` | `127.0.0.1` | [.env.example](../../.env.example), [docker-compose.production-legacy-bots.yml](../../docker-compose.production-legacy-bots.yml) |
| `VK_BOT_ENABLED` | см. источник | [java-bot/bot-core/src/main/resources/application-shared.yml](../../java-bot/bot-core/src/main/resources/application-shared.yml) |
| `VK_BOT_HTTP_PORT` | см. источник | [docker-compose.production-legacy-bots.yml](../../docker-compose.production-legacy-bots.yml) |
| `VK_BOT_TOKEN` | закрытое значение | [docker-compose.production-legacy-bots.yml](../../docker-compose.production-legacy-bots.yml), [java-bot/bot-core/src/main/resources/application-shared.yml](../../java-bot/bot-core/src/main/resources/application-shared.yml) |
| `VK_CONFIRMATION_TOKEN` | закрытое значение | [docker-compose.production-legacy-bots.yml](../../docker-compose.production-legacy-bots.yml), [java-bot/bot-core/src/main/resources/application-shared.yml](../../java-bot/bot-core/src/main/resources/application-shared.yml) |
| `VK_GROUP_ID` | см. источник | [docker-compose.production-legacy-bots.yml](../../docker-compose.production-legacy-bots.yml), [java-bot/bot-core/src/main/resources/application-shared.yml](../../java-bot/bot-core/src/main/resources/application-shared.yml) |
| `VK_OPERATOR_CHAT_ID` | см. источник | [docker-compose.production-legacy-bots.yml](../../docker-compose.production-legacy-bots.yml), [java-bot/bot-core/src/main/resources/application-shared.yml](../../java-bot/bot-core/src/main/resources/application-shared.yml) |
| `VK_RETRY_DELAY` | см. источник | [java-bot/bot-core/src/main/resources/application-shared.yml](../../java-bot/bot-core/src/main/resources/application-shared.yml) |
| `VK_WEBHOOK_ENABLED` | см. источник | [docker-compose.production-legacy-bots.yml](../../docker-compose.production-legacy-bots.yml), [java-bot/bot-core/src/main/resources/application-shared.yml](../../java-bot/bot-core/src/main/resources/application-shared.yml) |
| `VK_WEBHOOK_SECRET` | закрытое значение | [docker-compose.production-legacy-bots.yml](../../docker-compose.production-legacy-bots.yml), [java-bot/bot-core/src/main/resources/application-shared.yml](../../java-bot/bot-core/src/main/resources/application-shared.yml) |

## WEB

| Переменная | Пример из шаблона | Источники |
| --- | --- | --- |
| `WEB_REPLICAS` | см. источник | [scripts/docker-production-up.sh](../../scripts/docker-production-up.sh) |

## WORKER

| Переменная | Пример из шаблона | Источники |
| --- | --- | --- |
| `WORKER_REPLICAS` | см. источник | [scripts/docker-production-up.sh](../../scripts/docker-production-up.sh) |

## Прочие

| Переменная | Пример из шаблона | Источники |
| --- | --- | --- |
| `ACTION` | см. источник | [scripts/docker-production-backup.sh](../../scripts/docker-production-backup.sh), [scripts/docker-production-legacy-bots.sh](../../scripts/docker-production-legacy-bots.sh) |
| `BACKUP` | см. источник | [scripts/docker-production-down.sh](../../scripts/docker-production-down.sh), [scripts/docker-production-up.sh](../../scripts/docker-production-up.sh) |
| `BOT` | см. источник | [scripts/docker-production-legacy-bots.sh](../../scripts/docker-production-legacy-bots.sh) |
| `BUILD` | см. источник | [scripts/docker-production-up.sh](../../scripts/docker-production-up.sh) |
| `COMPONENT` | см. источник | [scripts/docker-production-credential-migration-apply.sh](../../scripts/docker-production-credential-migration-apply.sh) |
| `COMPONENTS` | см. источник | [scripts/docker-production-backup.sh](../../scripts/docker-production-backup.sh) |
| `DAEMON` | см. источник | [scripts/run-backup-policy.sh](../../scripts/run-backup-policy.sh) |
| `DESTINATION` | см. источник | [scripts/docker-production-backup.sh](../../scripts/docker-production-backup.sh) |
| `DETACH` | см. источник | [scripts/docker-production-up.sh](../../scripts/docker-production-up.sh) |
| `EDGE` | см. источник | [scripts/docker-production-down.sh](../../scripts/docker-production-down.sh), [scripts/docker-production-up.sh](../../scripts/docker-production-up.sh) |
| `FORCE` | см. источник | [scripts/bootstrap-first-run.sh](../../scripts/bootstrap-first-run.sh), [scripts/run-backup-policy.sh](../../scripts/run-backup-policy.sh), [scripts/stop-backup-policy-runner.sh](../../scripts/stop-backup-policy-runner.sh) |
| `HOSTNAME` | см. источник | [docker/panel-entrypoint.sh](../../docker/panel-entrypoint.sh), [spring-panel/src/main/resources/application.yml](../../spring-panel/src/main/resources/application.yml) |
| `IFS` | см. источник | [docker/backup/files-restore-rehearsal.sh](../../docker/backup/files-restore-rehearsal.sh) |
| `KRB5CCNAME` | см. источник | [scripts/run-backup-policy.sh](../../scripts/run-backup-policy.sh) |
| `LASTEXITCODE` | см. источник | [scripts/docker-alertmanager-delivery-smoke.ps1](../../scripts/docker-alertmanager-delivery-smoke.ps1), [scripts/docker-production-storage-backfill.ps1](../../scripts/docker-production-storage-backfill.ps1), [scripts/docker-production-storage-cutover-audit.ps1](../../scripts/docker-production-storage-cutover-audit.ps1) |
| `LOCALAPPDATA` | см. источник | [scripts/bootstrap-first-run.ps1](../../scripts/bootstrap-first-run.ps1), [scripts/preflight-windows.ps1](../../scripts/preflight-windows.ps1), [scripts/stop-windows-runtime.ps1](../../scripts/stop-windows-runtime.ps1) |
| `MARKER` | см. источник | [scripts/install-backup-policy-runner.sh](../../scripts/install-backup-policy-runner.sh) |
| `MAX` | см. источник | [scripts/docker-production-up.sh](../../scripts/docker-production-up.sh) |
| `MODE` | см. источник | [scripts/docker-production-backup.sh](../../scripts/docker-production-backup.sh) |
| `OBSERVABILITY` | см. источник | [scripts/docker-production-down.sh](../../scripts/docker-production-down.sh), [scripts/docker-production-up.sh](../../scripts/docker-production-up.sh) |
| `PATH` | см. источник | [java-bot/bot-feedback-acceptance/run-max-media-acceptance.ps1](../../java-bot/bot-feedback-acceptance/run-max-media-acceptance.ps1), [scripts/bootstrap-first-run.ps1](../../scripts/bootstrap-first-run.ps1) |
| `PGDATABASE` | см. источник | [docker/backup/postgres-backup.sh](../../docker/backup/postgres-backup.sh), [docker/backup/postgres-restore-rehearsal.sh](../../docker/backup/postgres-restore-rehearsal.sh) |
| `PROJECT` | см. источник | [scripts/docker-production-credential-migration-apply.sh](../../scripts/docker-production-credential-migration-apply.sh), [scripts/docker-production-credential-migration-status.sh](../../scripts/docker-production-credential-migration-status.sh), [scripts/docker-production-legacy-bots.sh](../../scripts/docker-production-legacy-bots.sh) |
| `RUNNER` | см. источник | [scripts/install-backup-policy-runner.sh](../../scripts/install-backup-policy-runner.sh), [scripts/start-backup-policy-runner.sh](../../scripts/start-backup-policy-runner.sh) |
| `TELEGRAM` | см. источник | [scripts/docker-production-up.sh](../../scripts/docker-production-up.sh) |
| `TMPDIR` | см. источник | [scripts/run-backup-policy.sh](../../scripts/run-backup-policy.sh) |
| `USERPROFILE` | см. источник | [scripts/resolve-java-home.ps1](../../scripts/resolve-java-home.ps1) |

