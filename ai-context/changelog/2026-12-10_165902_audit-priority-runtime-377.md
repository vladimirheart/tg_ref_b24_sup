# Приоритетные исправления аудита: выпуск и checkpoint

Промты пользователя:

> делай

> твоя работа остановилась. продолжи с места остановки

Дата: 10.12.2026 16:59 МСК. Задача: 01-377. Baseline: 4f7e967b2602693c4c7a25314905e6d8aded0e44.

Source phase применена отдельно: 87 файлов, включая сохранённый pending аудит 01-376; source-manifest фиксирует exact hashes. Убраны из scope 10 файлов с отличием только EOL. Commit/staging/push не выполнялись.

Runtime phase: `iguana-panel:audit-377-4f7e967b-20261210` / `sha256:ee976bb0d8502da5d86f6ed4cc6cc03b91f0f5b5ba45856fd510d3fa2e861db9`, web+worker healthy. Сборка от pinned рабочего JAR: зависимости и прочие классы побайтно сохранены; проверенные классы/ресурсы заменены, два старых private class удалены. Source patch и исходный полный build закреплены hashes. Nginx syntax check и reload выполнены.

Проверки: Java110/0 skipped, Node3, browser12/24 views; release-readiness GREEN. 22 HTTP localhost/LAN, private scrape, assets hashes; schema113/fingerprint неизменны, idle-in-transaction0/lock-waiters0. Env/mounts/pools, другие контейнеры, runner и четыре Java PID сохранены. Production migration/backfill и тестовые сообщения не выполнялись.

Rollback: web `sha256:6fa8f3f7e3c749d029c67aff35b3bffbcf8b6cc83a69842891caad746a1fd852`; worker `sha256:f1cf9925c14384157195e781e0712f12ba01348a9a1a3ecfc3de93304dbe578e`; исходный ingress сохранён вне репозитория. Rollback не выполнялся. Права/scope/owner identity/feedback provenance и ботовый протокол сохранены; функциональная приёмка пользователя ещё не выполнена.

Обновлены отчёт и task status 🟣. Legacy bot durable-number protocol, workload fencing, HA и cold-build унификация остаются отдельным scope. Изолированный SQL p95 311ms на 10k clients/10 readers не является тестом вместимости всего проекта.
