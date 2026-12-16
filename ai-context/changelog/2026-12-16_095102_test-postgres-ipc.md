# Достаточный IPC для PostgreSQL полного тестового прогона

Дата: 16.12.2026.

Промт пользователя: «твоя работа остановилась из-за отсутствия токенов. токены доступны -  продолжи с места остановки».

Полный выпускv1 остановился на SQL53100 при проверке Flyway-схемы
UiEventOutboxScopePostgresIntegrationTest. Docker default /dev/shm64MiB
оказался недостаточен для parallel hash большого тестового каталога.

- PostgresqlJdbcTestSupport задаёт256MiB shared memory только своему
  изолированному Testcontainers PostgreSQL.
- На отдельных PostgreSQL16 одинаковый запрос с CPU2/RAM512MiB:
  IPC64MiB RED, IPC256MiB GREEN, OOMfalse в обоих случаях.
-16проверок событий прошли, а вместе с regression документа —106GREEN,
  failures/errors/skipped0. Полный свежий выпуск ещё обязателен.
- Production PostgreSQL, его лимиты и JDBC-пулы не изменялись.
  SQL-проверки/constraints и набор выпускных gates сохранены.
- Ошибочный полный журналv1 сохранён; подготовлен отдельный запускv2.

Evidence: C:/1C/backup/dialog-performance-383-20261215/postgres-shm-proof.json
и release-blockers-green-v1.log. Задача01-387.
