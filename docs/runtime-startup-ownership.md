# Владелец startup-операций

Актуально на 08.12.2026. `APP_RUNTIME_ROLE` разделяет web, worker, supervisor
и migrator; локальный `all` — отдельный совмещённый сценарий.

## Схема и seed

Flyway владеет PostgreSQL migration chain. В разделённом Compose изменения
схемы выполняет one-shot `db-migrate`, долгоживущие роли ждут успешного завершения.
`APP_RUNTIME_EXIT_AFTER_MIGRATION=true` завершает этот процесс. JPA не должна
создавать параллельную схему, Spring Session JDBC schema также принадлежит Flyway.

Startup guard не заменяет migration ownership. Новый runner/initializer должен
иметь явную роль и повторяемое поведение; создающие shared state операции
не должны молча повторяться на каждой web-реплике.

## Runtime-роли

- Web: локальные HTTP/SSE resources и пользовательские запросы.
- Worker: background side effects, queues, мониторинг и durable follow-up.
- Bot-runner: подготовка/контроль активных каналов и child process lifecycle.
- Migrator: изменение схемы и необходимые startup prerequisites перед сервисами.

Общий shared config проверяется до старта. Ключ encrypted credentials должен
сохраняться; role-specific запуск не генерирует ему замену. Старые `.db` файлы
не являются live fallback и не запускают скрытый import/recovery при старте.

## Изменение startup-кода

Проверьте новую и существующую PostgreSQL, повторный запуск, отсутствие дублей
на второй реплике, отказ при недоступном обязательном сервисе и сохранность
данных при ошибке seed. Доставку провайдеру не подтверждает один healthy startup.

[Роли](runtime-deployment-roles.md) · [миграции](db/migration-guide.md)
· [выпуск](runbooks/production-launch-checklist.md).
