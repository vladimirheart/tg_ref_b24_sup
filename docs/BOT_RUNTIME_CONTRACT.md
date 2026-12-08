# Контракт backend и ботов

Актуально на 08.12.2026. Документ описывает текущие границы runtime, а не журнал
старых выпусков. Установленные flags, каналы, секреты и версии проверяются отдельно.

## Владельцы

Backend владеет бизнес-схемой, доступом, обращениями, историей, очередями и
операторскими действиями. Bot runtime — transport adapter, анкета и обработка
provider events по проверенному контракту. Supervisor bot-runner запускает
один отдельный процесс активного канала; static bots — аварийная совместимость.

MAX webhook проходит через backend relay. Обычный MAX runtime использует
polling; webhook выбирается явно. VK в supervisor-контуре использует long-poll;
edge compatibility route на static bot-vk не является relay к динамическому
child. Его ограничения описаны в [edge runbook](runbooks/docker-production-edge-deploy.md).
Внутренний listener бота не публикуется напрямую.

## Идентичность и доступ

Канал определяется canonical channel ID/platform из launcher и текущей записи
backend, а не произвольной подписью incoming payload. Child получает scoped
SQL/Rabbit principal; прямые права на бизнес-таблицы, DDL, role memberships и
BYPASSRLS не являются его нормальным контрактом.
Унаследованный environment фильтруется. Supervisor передаёт только разрешённые
runtime inputs: поэтому изменение `.env` родителя должно поддерживаться
явным контрактом запуска child.

Backend повторно проверяет channel/platform/current principal, ticket owner,
scope BUSINESS/GENERAL и точный root. Display number, username и ФИО не
подменяют идентичность. Revocation запрещает новые действия; уже подтверждённая
provider receipt не должна теряться из-за отзыва допуска после отправки.

## Internal API и queue boundary

Внутренний API расположен под `/internal/api/bot/**`; public operator API
использует собственную session/CSRF/access boundary. Не используйте общий
control-plane token как замену scoped child credentials.

В зависимости от конкретного authenticated internal route применяется token,
request signature и idempotency guard. Signature contract использует HMAC-SHA256
над method, path/query, timestamp и SHA256 исходных body bytes. Настройки и
точный порядок полей: [интеграционный контракт](integration-contract-hardening.md)
и [InternalBotApiRequestGuardService](../spring-panel/src/main/java/com/example/panel/security/InternalBotApiRequestGuardService.java).

AMQP publisher identity подтверждается broker user_id и подписью исходных bytes.
Outbox/inbox, retries, DLQ и provider receipts принадлежат конкретным этапам
доставки. Наличие сообщения в очереди не является подтверждением его получения клиентом.
Child не получает broker management/configure/impersonator права для обычной работы.

## Анкета и сообщения

Backend хранит первоначальный текст клиента и контекст анкеты. Выбор прошлых
значений/бизнеса/локации не должен уничтожать текст до вопросов. Новое сообщение
после публикации добавляется к обращению, а не перезаписывает историю предыдущего.
Видимость GENERAL очереди и BUSINESS scope определяется серверной access policy,
а не одним набором вопросов. Операторские ответы и внутренние сообщения сотрудников
разделены; внутренние сообщения не попадают в provider send path.

Анкета, initial attachments, forwarded/reply media и follow-up используют
свои admission/identity/provenance checks. Ранний root/channel admission не
разрешает игнорировать изменение состояния до записи. Проверки hash/owner и
исходной длины сохраняются при снятии локальных byte caps.

## Результат отправки

- Provider accepted с durable receipt: можно подтвердить уже известный успех,
  не отправляя повторно.
- Явный provider/proxy отказ: сохраняется доступная безопасная причина.
- SENDING/UNKNOWN/потерянный HTTP-ответ: исход не доказан, автоматический
  повтор на другом host/с другими credentials может создать дубль.
- Повтор webhook/event: inbox/idempotency должен сохранить один бизнес-эффект.

Получение номера обращения клиентом имеет собственную delivery попытку.
Ошибка acknowledgement не означает, что root не создан. Технические уведомления
используют пользовательский номер, а не сырой UUID. Чтение receipt и повтор
отправки — разные операции.

## Файлы

Прежние дополнительные byte caps приложения/Nginx отключены. Непустота,
hash/filename/count, scope и credential guards остаются. Ограничения API
мессенджера и внешнего proxy обрабатываются по фактическому ответу.
Выдача файла требует READ соответствующего обращения/задачи/анкеты.
Для provider/media recovery: [ошибки файлов](runbooks/message-upload-errors.md),
[MAX media](runbooks/max-linked-questionnaire-media.md).

## Lifecycle и диагностика

Healthy/readiness подтверждают готовность процесса, а не полный provider smoke.
Проверяйте canonical channel, supervisor/child PID, выбранный transport profile,
internal auth, broker/DB principal, ingress/outbox/receipt и видимость в панели.
Рабочий bot host/profile сохраняется при transient failure, если recovery policy
не разрешает иное. Не запускайте второй consumer ради проверки.

Child default pool: minimumIdle5, maximumPoolSize20, idleTimeout120000ms.
SQL role quota — отдельное суммарное ограничение login. См.
[SSE/пулы](runbooks/sse-child-pools.md) и
[изоляция транспорта](runbooks/child-transport-isolation.md).

## Обновление и приёмка

Собирайте совместимые backend и child artifacts, меняйте только нужные роли,
сохраняйте rollback images/settings. Миграции и principal provisioning
выполняются только когда требуются выбранной ревизией, не по старому журналу.
На изолированной среде проверяются повтор event, отказ, потеря процесса,
unknown provider outcome, scope/rebind/revoke и целостность media.
Реальную внешнюю доставку подтверждает отдельный согласованный provider smoke.

[Java build](java_bot.md) · [контракт ingress/egress](integration-contract-hardening.md)
· [операторские действия](runbooks/panel-only-operator-actions.md)
· [feedback recovery](runbooks/feedback-delivery-recovery.md).
