# Docker-контур Iguana

Актуально на 08.12.2026. Source of truth:
[основной Compose](../docker-compose.production-contour.yml),
[edge](../docker-compose.production-edge.yml),
[observability](../docker-compose.production-observability.yml),
[backup](../docker-compose.production-backup.yml).

## Топология

Основной контур: PostgreSQL 16, RabbitMQ 3.13, Redis 7, MinIO, shared-config-check,
one-shot db-migrate, panel-web, ops-worker, bot-runner и Nginx panel-direct.
Docker image собирает backend и transport JAR на Java 25; final runtime также Java 25.
Точные версии образов смотрите в Compose, установленные digest — в Docker.

panel-web не публикует host port напрямую: loopback ingress panel-direct обычно
доступен через 127.0.0.1:8080. Public edge настраивается отдельным overlay.
Инфраструктурные порты по умолчанию привязаны к loopback. MAX webhook
идёт через backend; VK compatibility route и его ограничения описаны в
[edge runbook](runbooks/docker-production-edge-deploy.md). Child listeners
остаются внутренними.

## Подготовка и запуск

Подготовьте `.env`, реальные secrets и внешние каталоги. Затем:

```powershell
.\scripts\docker-production-up.ps1 -ValidateOnly
.\scripts\docker-production-up.ps1 -Build
```

Параметры helper: `-Edge`, `-Observability`, `-Backup`, `-NoDetach`,
`-WebReplicas`, `-WorkerReplicas`. Legacy platform switches не заменяют
штатный dynamic supervisor. Bash-версия: `scripts/docker-production-up.sh`.

Прямой Compose подходит для заранее проверенного environment, но helper
дополнительно выполняет preflight. `-AllowInsecureDefaults` не является
обычным способом выпуска рабочей установки.

## Данные

| Host input | Путь в контейнере |
| --- | --- |
| `IGUANA_SHARED_CONFIG_DIR` | `/opt/iguana/config/shared` |
| `IGUANA_ATTACHMENTS_DIR` | `/opt/iguana/attachments` |
| `IGUANA_LOGS_DIR` | `/opt/iguana/logs` |

Default shared config расположен вне checkout в `../iguana-runtime/tg_ref_b24_sup/shared-config`.
PostgreSQL/RabbitMQ/Redis/MinIO используют persistent named volumes.
Сохраните Compose project name и фактические mounts при переносе. Для RabbitMQ
важна также существующая node identity/hostname: смена может выбрать другой
каталог состояния даже при сохранённом volume.

## Роли и пулы

`bot-runner` запускается один раз. Worker по умолчанию тоже один; масштабирование
возможно только при выполненных lease/claim/SINGLETON gates. Web scaling требует
работающих общих JDBC sessions и Redis UI fanout.

Веб-пул задаётся `APP_PANEL_WEB_DB_MAX_POOL_SIZE` (default15). Общий panel JVM
default задаёт `APP_POSTGRES_POOL_MAX_SIZE` (6), child defaults —5 idle/20 max.
PostgreSQL default max_connections550. Лимиты относятся к подключениям,
не к числу операторов или диалогов.

## Проверка и обновление

```powershell
docker compose -f docker-compose.production-contour.yml ps
docker compose -f docker-compose.production-contour.yml logs --tail 100 panel-web ops-worker bot-runner
Invoke-WebRequest http://127.0.0.1:8080/actuator/health/readiness
```

Всегда используйте полный актуальный набор overlays. До recreate сохраните
image IDs, конфигурацию ролей, backup и rollback. Не делайте `down -v` ради
обычного обновления. Проверяйте отдельно readiness, login/session, очереди,
авторизованный UI и двустороннюю доставку на согласованном канале.
Инструкция: [production launch](runbooks/production-launch-checklist.md).

## Обслуживание Docker-хранилища

```powershell
.\scripts\docker-maintenance.ps1
```

Сначала изучите отчёт. Helper после успешного detached build может удалять
старые собственные untagged images согласно retention; это не удаление данных
или разрешение очистить все Docker volumes. Сохраняйте tagged rollback images
до приёмки. Очистка данных внутри Docker и уменьшение файла WSL/VHDX — разные
операции, место host disk может возвращаться не сразу.

[Роли](runtime-deployment-roles.md) · [backup](runbooks/production-backup-recovery.md)
· [edge](runbooks/docker-production-edge-deploy.md) · [мониторинг](runbooks/production-observability-contour.md).
