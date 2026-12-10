# Приоритетные исправления архитектурного аудита — source

Дата: 10.12.2026 16:39:23 МСК. Baseline: 4f7e967b2602693c4c7a25314905e6d8aded0e44.

Промты пользователя:

```text
делай
```

```text
твоя работа остановилась. продолжи с места остановки
```

Изменены клиентские SQL/пагинация/аналитика и их UI, обработка конкурирующих фильтров, shared-work SSE enqueue, bounded outbox/monotonic cursor, private nginx scrape и исполняемые проверки выпуска. Обновлены документация и предметные правила; CSS-селекторы не менялись, две charset декларации и cache versions согласованы с Sass. Не менялись production пулы, schema или bot/GENERAL/feedback контракты. Старый аудит 01-376 сохранён.

Проверено: Java 110 без ошибок/пропусков, Node3, browser12/24views, isolated nginx404/200, release-readiness, package, SQL10k/10readers/30requests/p95 311ms. Это не полная нагрузочная приёмка панели. Источник и runtime разделены; source operator не делает staging/commit/push/deploy/migration. Runtime — отдельная фаза с guarded plan/rollback.
