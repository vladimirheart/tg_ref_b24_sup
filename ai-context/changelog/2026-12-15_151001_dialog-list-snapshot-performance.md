# Ограниченное чтение диалогов и стоимость SQL

Время: 15.12.2026, около 15:10 МСК.

Промты пользователя:

- «1. вероятнее всего это причина недостаточности ресурсов, хотя не на столько должно быть плохо - нужно решать проблему
2. не интересно - можно удалить, т.к. это тестовые обращения и проблем могло быть много
3. вроде работает на примере tst.
4. не понял - раскрой задачу
5. уже пушнул».
- «твоя работа остановилась из-за отсутствия токенов. токены доступны -  продолжи с места остановки».
- Ответ на вопрос о памяти: «Освобожу память».

Baseline main: 2d6086ecc29ddd0af023be0c829cb99cb71e4d95.
Изменения находятся в отдельном checkout, main и рабочий образ не изменены.

Области: DialogLookupReadService, DialogListPageSql, PostgreSQL pagination
и новый DialogListReadSnapshotPostgresTest; правило18, docs/README,
docs/audits/dialog-list-performance-2026-12-15.md, задача01-383.

- Общий latest_message_ids заменяет per-root lookup последних сообщений.
- Ключи и ограниченные details читаются в одном read-only REPEATABLE_READ snapshot.
  Существующая транзакция сохраняет single-statement путь и собственные записи.
- В обычном отборе не материализуются неиспользуемые SLA/ответственный.
  Preview читает историю активных и bucket unread назначенных; подробные
  поля unread и прежняя sender-классификация сохранены.
- Разрешение аватаров происходит после JDBC result set и собственного snapshot.
  Ошибка ограниченного details чтения не скрывается пустым результатом.
- Baseline RED: 20 000 message probes; GREEN: один проход. Отдельный RED
  подтверждает лишний responsible join; regression GREEN устраняет его.
- 27 целевых проверок GREEN, без failures/errors/skipped: snapshot concurrent
  commit, rollback, один JDBC connection, caller transaction, сравнение полей,
  preview/legacy sender, отдача соединения перед object storage.
- Смешанная нагрузка 10 операторов/120 секунд/10 000 корней/30 000 history:
  p95 списка 9149,5 → 3012,2 мс, карточки 5159,0 → 1837,1 мс,
  операций списка 91 → 219, pending max18 → 1. Errors0, drain0/0 дважды.
  PG2CPU/1GiB, пулы15/6 неизменны. Windows RAM оставалась ограниченной.
- Полный clean выпуск начат отдельно; его результат и фактическое применение
  ещё не объявлены. Evidence: C:/1C/backup/dialog-performance-383-20261215.
