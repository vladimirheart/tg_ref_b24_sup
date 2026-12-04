# Оптимизация после мини-мониторинга — 01-343

Время: 2026-12-04T11:01:54+03:00 (Europe/Moscow).
Промт пользователя: «делай.»
Уточнение: «запроси ещё раз - не увидел запроса» (UAC восстановления Docker).
Контекст: рекомендации после обхода страниц в 01-342.

Изменены Compose healthcheck RabbitMQ; summary reader/repositories и route delivery
snapshot инцидентов; выборки telemetry gap breakdown; sidebar status API/JS;
UI outbox/realtime и polling внутренней переписки; cache tokens; regression tests;
rules/10, task list и details/01-343.

Сохранены JSON summary, manual priority, scope/identity, доступ к сообщениям,
notification policy, категории, вложения и штатные JDBC/DB ограничения.
Проверки: 612 Java/PostgreSQL в консолидированном наборе нескольких прогонов
(390+139 актуальных на Java25/release17, 83 не затронутых последней коррекцией
случая на Java17), 284 Node, browser fixture, Compose,
executable JAR/resources/source hashes. Fixture 143000 событий: 11 запросов,
143 context rows в Java. Подробные ограничения измерения и baseline RED старого
identity fixture описаны в task details; assertions получателей не ослаблены.

Новый код в рабочем контуре не активирован; миграций/backfill/replay не было.
После отказа VM и подтверждения UAC выполнено восстановление Docker Desktop:
те же15 контейнеров/образов, web/worker/runner healthy, login/readiness200,
supervisor+3 child JVM. Причина отказа WSL не установлена. В завершающем
ограниченном тесте Windows кратковременно имел96MiB свободной RAM; все samples
readiness200, после тестов JDBC connections=0, собственные test containers удалены.
Source operator
отделён от staging/commit/push/deploy, rollback images сохранены.
