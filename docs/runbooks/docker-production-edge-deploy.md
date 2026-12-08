# Публичный Nginx и внутренний вход

Проверено по Compose/templates 08.12.2026. `panel-web` — HTTP upstream;
`ops-worker` и bot-runner не являются публичными web-серверами.

## Подготовка и запуск

Проверить [основной контур](../docker-production-contour.md), общий master key
credentials и `IGUANA_PUBLIC_HOST`. Для TLS нужны `fullchain.pem`/`privkey.pem`
в путях, указанных edge Compose; private key хранится вне публичных артефактов.
Локальный run-windows.bat не запускать параллельно production.

```powershell
.\scripts\docker-production-up.ps1 -Edge -ValidateOnly
.\scripts\docker-production-up.ps1 -Build -Edge -WebReplicas 2 -WorkerReplicas 1
```

```bash
./scripts/docker-production-up.sh --edge --validate-only
./scripts/docker-production-up.sh --build --edge --web-replicas 2 --worker-replicas 1
```

Это запуск выбранного контура. Для точечного изменения существующего release
сохранять его полный manifest/ENV и менять нужную роль через `--no-deps`.

## Реальная матрица маршрутов

| Внешний путь | Реализация |
| --- | --- |
| `/`, UI/API | `panel-web:8080` |
| `/webhooks/max/<channelId>` | backend relay к нужному child |
| `/webhooks/vk/<groupId>` | compatibility route `bot-vk:8080/callbacks/vk/<groupId>` |
| `/internal/api/bot/**`, `/internal/observability/**` | закрыты на public edge, 404 |
| `/actuator/prometheus` | закрыт на public edge, 403 |

Static `bot-vk` отсутствует в canonical supervisor Compose. Поэтому его route
не является готовым webhook relay к dynamic VK child. Обычный VK использует
long-poll; специальная callback topology требует отдельной проверки. MAX
обычно также polling, webhook включается явно. Не открывать child-порты наружу.

`panel-direct` даёт loopback-доступ `http://127.0.0.1:8080` по умолчанию;
host port принадлежит proxy, а не каждой web-реплике. Docker DNS/resolve
позволяет обновлять web upstream без закрепления container IP.

SSE на `/api/events/stream` и `/api/general-tickets/events/stream` использует
180s read timeout и отключённые buffering/cache; heartbeat приложения — 25s.
Общий HTTP read timeout — 60s. Поставляемый Nginx не ограничивает размер
body (`client_max_body_size 0`). Внешний proxy может иметь свой предел:
[ошибки файлов](message-upload-errors.md).

## Проверка

Проверить HTTP/TLS redirect, UI с другой машины, закрытые internal routes,
SSE heartbeat/reconnect и реальные proxy errors. При нескольких web-репликах
проверить JDBC session continuity и Redis fanout.
`scripts/docker-production-role-smoke.ps1` использует отдельный тестовый
проект/volumes; его актуальные singleton guards имеют приоритет над старыми
ожиданиями нескольких workers. Не запускать smoke с рабочими project/volumes.
