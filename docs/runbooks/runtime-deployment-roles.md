# Эксплуатация отдельных ролей

Проверено по исходникам 08.12.2026. Полная матрица находится в
[описании ролей](../runtime-deployment-roles.md), параметры запуска —
в [Docker contour](../docker-production-contour.md).

| Сервис | Назначение | Штатное число |
| --- | --- | ---: |
| `db-migrate` | Flyway/startup preparation, one-shot | 1 |
| `panel-web` | HTTP/UI, текущие права и SSE | 1 или больше после проверки |
| `ops-worker` | фоновые операции, inbox/outbox, schedulers | 1 |
| `bot-runner` | supervisor дочерних transport JVM | 1 |

Не увеличивать worker replicas, пока `singletonWorkloads` не пуст и
соответствующие workloads не получили доказанную распределённую координацию.
У bot-runner один владелец child lifecycle; второй supervisor может запустить
конкурирующий ingress для тех же credentials.

## Проверка и точечный выпуск

В `/actuator/info` смотреть `iguanaRuntime.role`, `instanceId`,
`enabledWorkloads`, `singletonWorkloads`. Доступность endpoint зависит от
настроек безопасности; не открывайте actuator наружу ради диагностики.
У мигратора требуется exit 0; остальные роли не выполняют Flyway сами.

Сохранить фактические Compose project/file/env-file, image IDs, mounts и
runtime settings. Для существующего release использовать его полный набор
`-f` и закреплённый image, затем `up -d --no-deps <service>`.
Не запускать голый старый Compose вместо рабочего manifest: так можно
потерять override и вернуть старые flags/images.

`docker restart` не перечитывает `.env` и не устанавливает новый JAR.
Изменения образа/окружения требуют recreate нужной роли. Перезапуск web
не должен останавливать worker/ботов; смена bot artifact требует проверки
встроенных JAR и штатного перезапуска child через supervisor.

## Зависшие или повторные операции

Сопоставить instance ID с Redis leases и `backend_ops_command`:
status, claimed_by, claimed_at, heartbeat_at, attempt_count, last_error.
Проверить также JDBC locks и durable inbox/outbox. Истёкший HTTP timeout
не означает rollback операции. Сначала перечитать карточку и квитанцию.

Для нескольких web-реплик нужны общий JDBC session store, Redis fanout,
одинаковые секреты и доступ к одной конфигурации/файлам. Локальные bind
mounts в Compose не превращаются автоматически в multi-host хранилище.

Static bot services не входят в нормальный контур. Аварийный helper:
[legacy-static-bot-emergency.md](legacy-static-bot-emergency.md); не запускать
его одновременно с bot-runner.
