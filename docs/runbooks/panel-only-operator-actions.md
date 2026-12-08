# Операторские действия выполняются в панели

Проверено по исходникам 08.12.2026. Группы служат для уведомлений, TG/VK/MAX —
для клиентского обращения. Внешний username/admin группы или подпись child
не заменяют panel actor с текущими правами business/GENERAL.

## Поведение

Telegram group/supergroup/channel и несоответствие private sender/chat owner
отбрасываются до dedup, поиска root/channel, history, ответа, download или CAS.
Удалены group /reply, text ticket reference relay, operator edit, auto registration
и /confirm. Бот не меняет аудиторию уведомлений по команде участника группы.
Группа не продолжает private questionnaire того же user. VK проверяет direct
positive sender=peer ещё до actor/claim/restore; группа не расходует private
delivery key. Частные BUSINESS/GENERAL ответы продолжают прежний workflow.

Сводки/relay клиентских сообщений/unblock/digest в configured service chat
остаются разрешёнными уведомлениями с fresh exact recipient admission.
Новый код не создаёт отдельную таблицу привязки внешних операторов.

| Retired internal route | Результат |
| --- | --- |
| POST /internal/api/bot/tickets/{ticketId}/reopen |410 control-plane /403 child |
| PUT/DELETE /internal/api/bot/tickets/{ticketId}/activity |410 /403 |
| POST /internal/api/bot/tickets/{ticketId}/operator-relay |410 /403 |
| PUT /internal/api/bot/tickets/{ticketId}/operator-messages/{id} |410 /403 |
| PUT /internal/api/bot/channels/{channelId}/support-chat |410 /403 |

Без валидной аутентификации —401. Backend сначала проверяет подлинность, затем
отказывает до mutation idempotency cache; ранее сохранённый 200 не открывает
retired route. Child denied до ticket lookup, даже для своего канала/root.
Core HTTP helpers возвращают false/empty без HTTP. Local operator relay/config
отклоняются до SQL/JPA; operator edit возвращает false. Private client edit,
feedback/unblock submit, channel resolution и owned reads сохранены.
Trusted backend service methods не удалены: внешнего unowned route к ним нет.

## Проверка и совместимость

Проверять group/private sender, чужой owner, старый idempotency response,
CSRF и текущие права. Для client questionnaire/media/edit прежний private
workflow сохраняется; group reply/edit/confirm/add-bot не меняют историю,
клиента или аудиторию. Уведомления идут только в configured service chat.

Backend и child должны быть совместимы: один отказ retired API не обезвреживает
старый handler, способный вызвать SDK до проверки API. Выпуск и rollback
проверять по [контракту](child-transport-isolation.md), сохраняя receipts.
Сборка текущего source требует JDK 25; isolated JVM/SQL tests не заменяют
live provider smoke. [Доставка уведомлений](legacy-support-chat-delivery.md).
