# Функциональная приёмка выпуска

Проверено по текущим контрактам 08.12.2026. Этот список — процедура,
а не утверждение, что все проверки выполнены на установленном сервере.
Исторический GREEN отдельного среза не переносится на новый image автоматически.

## Условия и доказательства

Выбрать тестовые канал, бизнес/GENERAL queue и получателей. Зафиксировать
commit, image digests, полные container IDs, версии схемы/контрактов, flags,
маршрут API и время с часовым поясом. Подготовить backup и совместимый
rollback. Не использовать реальные переписки как случайные fixtures.

Для каждого сценария сохранять ожидаемый/фактический результат и безопасные
IDs/hash. Provider token, cookies, credentials и непроверенный текст клиента
не помещать в общий отчёт. Отдельно указывать simulated API, настоящий broker,
настоящую PostgreSQL, браузер и подтверждение конечным получателем.

## Минимальный smoke

| Область | Проверка |
| --- | --- |
| Startup | db-migrate exit 0, нужные роли здоровы, Flyway только у мигратора |
| Доступ | обычный/административный вход; forbidden settings скрыты и API закрыт; stale/blocked session отказ |
| Intake | текст до вопросов, анкета по binding, BUSINESS/GENERAL root, номер клиенту и полная история |
| Очередь | нужный оператор видит root; фильтры не обходят scope; чужая очередь недоступна |
| Действия | взять себе/передать/добавить участника/категорию/бизнес с актуальными правами; loading и безопасный timeout |
| Ответ | текст и файл доставлены выбранному клиенту, provider result и история согласованы |
| Внутренний чат | ФИО, emoji, файл, unread, autoscroll; клиент не получает содержимое |
| Заметки | создание из карточки без ухода, сохранение/повторное чтение с правильным scope |
| Клиенты | blacklist/unblock согласованы; stale request не ломает действующее состояние |
| Задачи | участник проекта читает задачи проекта; «Мои» учитывают личное участие; запрещённый WRITE отказ |
| Чат задачи | последние 20, scroll-up без прыжка, черновик/ошибка/retry, автор/admin edit, optimistic conflict |
| Отчёты | системный filter UI, удаление выбранной локации, loading/success/error применения, stale response guard |
| События | SSE на другой машине и между ролями/репликами, счётчики/inbox, fallback после разрыва |
| Ресурсы | HTTP latency/errors, Hikari active/pending, locks, outbox/DLQ/storage без накопления после действий |

Звук проверять после взаимодействия со страницей, с разрешённым audio в браузере.
Сообщение об успехе HTTP не заменяет проверку клиента; timeout не означает
недоставку. Ошибки API/proxy проверять отдельно для upload-init, bytes и send.

## Расширенные recovery gates

### Автозакрытие и follow-up

На изолированной PostgreSQL воспроизвести старый self-deadlock как baseline RED,
проверить regression GREEN, rollback intent, повтор, отсутствие дублей задачи
и освобождение JDBC. Проверить owner identity, task links/members, права,
scope и feedback provenance. Production kill/DDL для этого не требуются.
Контракт: [transaction-boundaries.md](../architecture/transaction-boundaries.md).

### Доставка, оценка и аварийный перезапуск

В выделенном runtime-окне зафиксировать событие в обработке, остановить
соответствующее штатное приложение/launcher и запустить его обычным путём.
Сохранить event ID, payload SHA256, child PID, platform/channel/recipient,
ledger/receipt/outbox/queue до и после. Проверить исходный broker redelivery,
единственную отправку/строку оценки и отсутствие нового root.

`sending`/`uncertain` с положительной committed receipt допускает только
восстановление ledger; без квитанции остаётся blocked. Состояние `processing`
после сбоя не доказывает, что API не вызывался. Таймауты/пустая очередь не
разрешают resend. [Разбор одной попытки](feedback-delivery-recovery.md).
Live full-fleet gate оформляется собственным результатом; старые изолированные
kill/replay тесты не объявляют его пройденным.

### Question-flow, media и AI scope

Проверить Telegram/VK/MAX × BUSINESS/GENERAL в используемых режимах:
restore анкеты, stale binding, replay, revoke/rebind, фактические bytes/hash,
отсутствие повторного download/history/send. MAX forward/reply не должен
дублировать цитируемый файл. Не требовать неиспользуемый webhook от polling.

Для scoped AI нужны тестовый business, явно reviewed source revision,
разрешённое exact rule, правильный control и единственная подтверждённая
отправка. Проверить отказ чужому owner/revision, revoke race и rollback.
LLM/full-payload — отдельный допуск; exact ответ не доказывает его.
После проверки отозвать временные rules/grants, сохранив audit/receipts.

### Отказ инфраструктуры и rollback

Проверить на отдельном стенде разрыв Redis/Rabbit/storage, web failover,
worker restart, backlog recovery и restore backup. Не переключать рабочую
среду на local fallback. Откат images не откатывает SQL/config bindings;
согласованность rollback проверяется явно.

## Критерии результата

PASS требует всех выбранных обязательных gates без дублей, утечки scope,
потери данных и неразобранного UNKNOWN. Отдельные pending/manual/provider
пункты перечислять явно. FAIL при потере истории/доставки, обходе прав,
росте блокировок/DLQ или невозможности восстановить контур.
Не ослаблять assertions или ограничения БД ради GREEN.

[Выпуск](production-launch-checklist.md) · [метрики](../observability-baseline.md)
· [контракт интеграций](../integration-contract-hardening.md)
· [права](../access-control.md).
