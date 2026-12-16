# Исправлен конфликт одинаковых параллельных загрузок GENERAL

Дата: 16.12.2026.

Промт пользователя: «твоя работа остановилась из-за отсутствия токенов. токены доступны -  продолжи с места остановки».

При полном проверенном выпуске01-383 тест concurrentDuplicatePostsSendAndStoreExactlyOnce
получил false для одного из одинаковых запросов. Это не таймаут.
На отдельной PostgreSQL16 воспроизведён конфликт уникального storage_key:
ON CONFLICT(request_key) не покрывал другой уникальный индекс при гонке.

- GeneralTicketDocumentReplyService: ON CONFLICT DO NOTHING с сохранением
  последующей проверки полного совпадения immutable intent.
- Constraints, scope/owner/grants/actor/destination, hash/bytes и запрет
  повторной отправки UNKNOWN сохранены; миграция не добавлялась.
- Тест синхронизирует две фактические INSERT, собирает исходные JDBC-ошибки,
  повторяет гонку10раз и проверяет завершение потоков. Проверки единственной
  отправки и сохранения не ослаблены.
- SQL baseline RED на20-й гонке; исправленный SQL200гонок GREEN.
  Java90проверок документа +16событий GREEN, failures/errors/skipped0.
- Изменения только в изолированном checkout; полный выпускv2 и runtime
  ещё не выполнены. Main на2d6086e, рабочий образ56dd/V114/V2 сохранён.

Evidence: C:/1C/backup/dialog-performance-383-20261215/
document-conflict-sql-red.json, document-conflict-sql-green.json,
release-blockers-green-v1.log. Задача01-386.
