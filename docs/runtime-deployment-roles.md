# Роли процессов и масштабирование

Актуально на 08.12.2026. Разделение ролей уже реализовано в основном Compose.

| Сервис | APP_RUNTIME_ROLE | Владелец работы | Обычное число реплик |
| --- | --- | --- | --- |
| `db-migrate` | `db-migrate` | Flyway/schema bootstrap, завершение после миграции | One-shot |
| `panel-web` | `panel-web` / `web` | HTTP, UI, sessions, SSE emitters |1 по умолчанию; больше после проверки shared dependencies |
| `ops-worker` | `ops-worker` / `worker` | Background jobs, consumers, outbox, monitoring |1 по умолчанию |
| `bot-runner` | `bot-runner` | Supervisor активных child runtimes |1 |
| Локальная совмещённая JVM | `all` | Разрешённые совмещённые работы | Один локальный процесс |

Синонимы `migrate`/`migrator` также поддержаны парсером роли. Назначение задаётся
конфигурацией, не hostname. `APP_INSTANCE_ID` нужен для диагностики и метрик.

## Распределение работ

Владелец каждой классифицированной работы задаётся runtime annotations/config.
Используются политики PROCESS_LOCAL, LEASED, BROKER_COMPETING_CONSUMER, SINGLETON.
Lease защищает конкретный эффект, а не автоматически делает весь worker
масштабируемым. Наличие SINGLETON/незавершённой проверки не разрешает worker xN.

`panel-web` хранит локальные SSE emitters; Redis fanout переносит события между
worker/web процессами. JDBC sessions сохраняются в общей PostgreSQL.
`bot-runner` не является ещё одной web-репликой и не должен дублировать supervisor.

## Запуск

Compose ждёт инфраструктуру и shared-config-check, затем успешный db-migrate.
После этого запускаются worker/runner/web и loopback proxy `panel-direct`.
Startup guards проверяют совместимость роли с работами. Общий image может
использоваться ролями с разными environment, pool budgets и entrypoints.

Проверьте фактический состав установки:

```powershell
docker compose -f docker-compose.production-contour.yml ps
docker compose -f docker-compose.production-contour.yml images
docker compose -f docker-compose.production-contour.yml logs --tail 100 db-migrate panel-web ops-worker bot-runner
```

При наличии overlays добавляйте их в том же порядке, что при запуске.
Не заменяйте существующую цепочку overrides одним базовым Compose-файлом.
UI-only release может менять только web image, если backend/child/schema
contracts совместимы; это решение фиксируется до выпуска.

## Источники

[Compose](../docker-compose.production-contour.yml),
[RuntimeRole](../spring-panel/src/main/java/com/example/panel/runtime/RuntimeRole.java),
[RuntimeRoleSafetyValidator](../spring-panel/src/main/java/com/example/panel/runtime/RuntimeRoleSafetyValidator.java),
[startup ownership](runtime-startup-ownership.md),
[операционный runbook](runbooks/runtime-deployment-roles.md).

Реестр обращений: HTTP/CSV обслуживает web, расписание `dialog-register-delivery`
принадлежит worker и выполняется раз в минуту. Для очереди нужен V113 от db-migrate.
Claim фиксируется до формирования файла и обращения к Telegram. Сетевой запрос
не держит внешнюю транзакцию/borrowed JDBC connection. Перезапуск в фазе отправки
оставляет результат `unknown`, чтобы не дублировать неподтверждённое сообщение.

## Продление владения и остановка работы

`runWithLease` продлевает Redis-ключ по исходному token каждые TTL/3.
При замене token, недоступности Redis, истечении безопасного срока или shutdown
дальнейшие checkpoint запрещены; выполняющий поток получает прерывание.
Перед HTTP handoff и переходом к следующему элементу выполняется свежая
проверка. Освобождение удаляет только собственный token; поток executor не
наследует выставленное этим механизмом прерывание от предыдущей работы.

| Группа | Владелец и дополнительная защита |
| --- | --- |
| UI outbox и уведомления | Redis lease; UI/history/first-response проходят до 200 записей с бюджетом 2 секунды, продолжая хвост; SQL cursor монотонный; потеря lease не проглатывается как ошибка отдельного события |
| Регистрационные уведомления | Redis lease прохода + immutable intent и SQL claim строки; HTTP вне JDBC-транзакции |
| Квитанции и feedback outbox | Существующие persisted claim/receipt правила, проверка перед отправкой или публикацией; правила replay сохраняются |
| RMS, iiko, NetBox в явных ролях | Scheduler ставит `backend_ops_command`; фактическая работа держит SQL claim с heartbeat, attempt/instance/lane fencing. Отказ heartbeat теперь останавливает работу перед следующим handoff |
| Прочие leased schedulers | Продление на весь синхронный проход, кооперативная остановка и существующие ограничения предметных сервисов |
| Legacy `ALL` и локальные async executors | Режим одного процесса; Redis вокруг enqueue не делает отложенную работу безопасной для нескольких реплик |

Прерывание не отзывает уже отправленный HTTP-запрос и не является общей
exactly-once гарантией внешних эффектов. Provider receipts, immutable recipient,
SQL claim и idempotency конкретной операции остаются обязательными.
Несколько worker не включаются самим этим изменением; для масштабирования
нужна отдельная проверка каждого workload, drain и согласованный rollout.
