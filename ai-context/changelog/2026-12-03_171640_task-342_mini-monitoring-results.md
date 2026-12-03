# 03.12.2026 17:16 МСК — Результаты мини-мониторинга (01-342)

Промты пользователя:
- «давай проведём мини-мониторинг нагрузки. по готовности я пробегусь по страницам - ну жно будет понять кто нагружает больше всего и по какой причине».
- «твоя работа остановилась из-за исчерпания токенов. токены доступны - продолжи с места остановки».
- «в целом пробежадся по страницам».

После штатного завершения первого сеанса запущено новое окно16:47:22–17:04:54МСК,
ready16:48:00; основной обход17:01–17:04. Collector остановлен, final SQL snapshot
получен. Проанализированы2104 timing records,337 host/PG snapshots и68 Prometheus
snapshots. SSE lifetime исключён из latency, SQL reset не выполнялся.

Установлена причина постоянных CPU peaks RabbitMQ: CLI ping каждые5сек. Контрольный
read-only ping3.21 CPU-seconds, тот же ping с command-only CLI runtime flags0.60сек;
постоянные config/environment не менялись. В transport analytics/incident summaries
подтверждены отдельные загрузки полных histories для каждого incident:541 SELECT,
143541 event rows. Наибольший ответ API1.224сек; 500/504 нет, Hikari pending=0.
Подготовлены измерения по страницам, фоновой базе, SQL и приоритетные рекомендации.
Это одиночный обход, не доказательство ёмкости на10 concurrent operators.

Файлы: task-list, details01-342 с полным результатом и этот changelog. Metadata
сначала проверена в sparse detached sandbox, затем применена в main под exact guards.
Application source/DB data/pools/права/monitoring policy не менялись. Runtime container
IDs/image IDs/start times/running states сохранены. Restart/deploy/migration/backfill/
replay/requeue/stats reset=false. Staging/commit/push=false; статус только🟣.
