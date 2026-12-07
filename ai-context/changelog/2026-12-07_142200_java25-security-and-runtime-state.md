# Java 25, Spring Boot 4.2 и защита credentials

- Время: `2026-12-07 14:22:00 Europe/Moscow`.
- Задача: `01-345`, статус 🟣 (ожидается пользовательская приёмка).
- Baseline: `b770c1402ad96cc6fec357699d9ed7f78d114b33`.
- Файлы/области: `.gitignore`, POM/wrappers/Dockerfiles/launchers,
  Spring main/test imports, security/password policy/legacy hash upgrade,
  session authority refresh, JSON compatibility, UI hints и browser QA,
  settings template/bootstrap, local-state tools, upgrade/validation docs,
  task list/details и credential rule. Полный список в
  `docs/java25-upgrade-validation.json`.

Промты пользователя:

```text
насколько актуальна текущая верси java проекта и насколько она отвечает требованиям безопасности и функционала
1. нужно удалить его из git, но чтобы не затронуть текущий проект
2. ок. давай обновлять. как и версию java
3. нужно исправить.
4. не совсем понятно как и сохранить бэкдор и скрыть его одновременно
5. это ок
не понял. конкретнее давай
я остановил тебя намеренно. забыл уточнить, что рабочая версия проекта находится на другой машине. вноси правки с этим учётом
```

Java target обновлён до 25, Boot до 4.2.0, Maven до 3.9.16,
AWS SDK до 2.60.0. RabbitMQ остаётся AMQP 0.9 через правильный новый starter.
JSON wire contracts сохранены через официальный Jackson 2 compatibility bridge.
Новые пароли требуют 12 Unicode code points; legacy credentials хэшируются
после успешного входа с условной записью для того же неизменённого аккаунта.
Прямой startup отвергает короткие и шаблонные технические ключи.
Внутренний API сохранён; скрытого обхода аутентификации не добавлено.
Снятые ограничения размера upload сохранены.

Исторические локальные БД и settings снимаются с отслеживания с проверкой
сохранности bytes. Добавлены sanitized template, bootstrap без перезаписи,
backup/restore tool, процедура подготовки другой рабочей машины до pull.
История Git не переписана. Ротация старого раскрытого NetBox token/паролей,
рабочие БД и deployment не выполнялись.

Проверки в isolated worktree: 2 801 Java test, 85 browser checks,
5 file-retention fixtures; ошибок и пропусков в этих выбранных проверках нет.
Панель и все bot modules включая opt-in acceptance собраны на Java 25.
Docker/real provider acceptance остаётся перед рабочим переключением.
Полный default integration suite без Docker не пройден; deprecated Jackson 2
bridge и сохранённые версии Telegram/VK SDK отражены в runbook.
Commit/push/deploy агент не выполнял.
