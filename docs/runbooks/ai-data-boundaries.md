# Границы данных и автоответов AI

Проверено по исходникам 08.12.2026. Этот документ описывает продуктовые
AI-функции панели. Наличие кода не означает, что все функции включены
в конкретном окружении или что внешняя модель принимает любые данные.

## Scope и источники

Scoped AI привязан к актуальному BUSINESS root: business, public ID,
channel, numeric user и точный raw owner. GENERAL/UNRESOLVED не становятся
источником чужого бизнеса. После смены поколения/бизнеса/канала старая
форма должна быть отвергнута, даже если пользователь ещё видит её в браузере.
READ, CONFIGURE и текущая учётная запись проверяются повторно при записи.

KNOWLEDGE — явно подготовленный материал бизнеса. MEMORY — вручную
проверенное решение из допустимой текстовой истории обращения. Выборка
истории проверяет owner и известные public ID/channel до LIMIT; чужая
строка не допускается по одному совпадающему raw ticket ID.
Исторические NULL metadata не доказывают scope: допустимость ручной
curation оценивается по оставшимся проверкам и явному review.

## Review и отправка клиенту

Материал имеет revision. Сохранение нового текста не переносит автоматически
одобрение старой revision. Разрешённое правило ответа связывает business,
точный trigger и проверенную revision источника; оно разрешает дословную
отправку этого ответа, а не вызов LLM с произвольным payload.
Контроль самого диалога может отключать AI и блокировать auto-reply.
Перед delivery повторяются scope, правила допуска и delivery identity.

Передавать в LLM можно только явно проверенный оператором текст в рамках
разрешённого workflow. Review одного материала не подтверждает всю переписку,
исходное непроверенное сообщение, media или URL. Вложения не получают
автоматического допуска в модель из глобального enabled flag.

Legacy AI Solution Memory и scoped KNOWLEDGE/MEMORY имеют разные формы и
проверки. [Редактирование legacy memory](../ai_solution_memory_editing.md)
не является способом обойти scoped review или business permission.

## Хранение и ручная очистка

AI-данные хранятся до ручного удаления; автоматического TTL для них нет.
Архивирование само по себе сохраняет текст. Очистка содержимого существующего
KNOWLEDGE/MEMORY заменяет title/body заглушками, устанавливает ARCHIVED,
повышает revision и оставляет metadata audit. ID/key/origin, история
диалога, fingerprints, evidence и резервные копии этим не уничтожаются.

MEMORY, потерявшие точную связь с исходным обращением, доступны в отдельном
списке «Материалы без обращения» только с нужным business ADMIN/CONFIGURE.
Обычный каталог не раскрывает чужой текущий root. Список постраничный;
точные BIGINT IDs не округляются в JavaScript. Восстановившаяся связь или
изменённая revision запрещают очистку из устаревшей формы.

«Очистить служебную историю AI» в текущем BUSINESS диалоге удаляет scoped
state/events и соответствующие служебные refs, оставляет одну metadata
отметку и сохраняет control с AI disabled/auto-reply blocked. Чат клиента,
материалы KNOWLEDGE/MEMORY и backups не входят в эту операцию. Нужны
текущий business ADMIN либо ALL_BUSINESSES ADMIN, право страницы и CSRF;
одного системного ROLE_ADMIN без business-допуска недостаточно.

Очистка использует snapshot/CAS и повторные проверки внутри SQL.
Конкурентное изменение или отзыв доступа даёт конфликт без частичного
удаления; ошибка audit откатывает всю операцию. Очистка истории не отменяет
уже принятую провайдером отправку и не разрешает повтор `UNKNOWN`.

## Диагностика и выпуск

Сначала проверить rollout flags, текущую binding/revision, business scope,
control и delivery status. Нельзя включать flags, перепривязывать рабочие
анкеты или отправлять тест клиентам только для проверки отображения UI.
Исторические результаты тестов другого image/маршрута не являются текущей
приёмкой; live provider и LLM проверки фиксируются отдельно.

Исходники:
[ScopedAiSourceService](../../spring-panel/src/main/java/com/example/panel/service/ScopedAiSourceService.java),
[ScopedAiReplyRuleService](../../spring-panel/src/main/java/com/example/panel/service/ScopedAiReplyRuleService.java),
[ScopedDialogAiWorkbenchService](../../spring-panel/src/main/java/com/example/panel/service/ScopedDialogAiWorkbenchService.java),
[ScopedDialogAiPersistenceService](../../spring-panel/src/main/java/com/example/panel/service/ScopedDialogAiPersistenceService.java).
См. [права](../access-control.md), [восстановление вопросников](questionnaire-runtime-recovery.md)
и [контракт доставки](../integration-contract-hardening.md).
