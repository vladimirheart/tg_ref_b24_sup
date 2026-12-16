# Удалены согласованные тестовые ошибки

Время: 15.12.2026, около14:00–14:14МСК.

Промт пользователя: «2. не интересно - можно удалить, т.к. это тестовые обращения и проблем могло быть много».

Области: четыре integration_inbound_event_inbox records, пять feedback DLQ messages, задача01-384/task-list; private evidence вне репозитория.

- Сохранены private копии всех4 inbox records и5 AMQP bodies/properties с ACLтолько пользователя/SYSTEM.
- После сравнения полного row hash и блокировки строк удалены inbox18/19/20/21, status failed от24.08.2026.
- Через manual AMQP acknowledgement удалены ровно2 MAX и3 Telegram DLQ message; перед каждымack проверялись bodySHA-256 иmessageID. Даты dead-letter25.11/08.12/09.12.2026.
- Сообщения не публиковались в livequeue, SQLdelete ограничен этими4id, без удаления обращений/истории. Источник приложения, V114/V2 и пулы не изменены.
- План и фактические результаты сохранены; задача🟣.
