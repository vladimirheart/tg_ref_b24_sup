# Транзакции автозакрытия и follow-up задач

Актуально на 08.12.2026. Это контракт целостности и восстановления, а не
рекомендация увеличивать пул при блокировке.

## Поток

1. Автозакрытие обновляет ticket/work spans/history и feedback provenance.
2. Намерение создать follow-up сохраняется в durable queue в той же логической
   операции закрытия. Rollback закрытия не оставляет исполняемую чужую задачу.
3. Worker обрабатывает committed PENDING intent отдельной короткой транзакцией.
4. Создание задачи, links/members и DONE marker фиксируются атомарно.
5. Ошибка откатывает эффект и оставляет intent для retry с backoff.

Вложенная REQUIRES_NEW-транзакция, пытающаяся вставить task_links к строке,
заблокированной её же незавершённой внешней транзакцией, создаёт self-deadlock.
Возврат к синхронному созданию задачи таким способом нарушает текущую границу.
Повтор worker после сбоя не должен создать вторую задачу.

## Что проверяется при обработке

Сохранённые ticket user/root/public ID, channel, BUSINESS scope, numeric owner
и точное имя аккаунта, assignee, feedback_context_epoch и payload. Изменение
провенанса/прав не разрешает присвоить задачу другому пользователю. Unknown
provider outcome не превращается в право новой внешней отправки.

## Диагностика

Проверьте `dialog_auto_close_follow_up_queue`: state, available_at, attempt_count,
last_error и task_id. Сопоставьте логи worker, blockers PostgreSQL и Hikari pending.
Не исправляйте очередь произвольным DONE и не удаляйте task_links ради снятия
блокировки. Сначала установите состояние исходного закрытия и существование задачи.
Provider I/O не должно удерживать транзакцию создания follow-up.

Источники:
[scheduler](../../spring-panel/src/main/java/com/example/panel/service/DialogAutoCloseSchedulerService.java),
[follow-up preparation](../../spring-panel/src/main/java/com/example/panel/service/DialogAutoCloseFollowUpTaskService.java),
[durable queue](../../spring-panel/src/main/java/com/example/panel/service/DialogAutoCloseFollowUpQueueService.java),
[dispatch](../../spring-panel/src/main/java/com/example/panel/service/DialogAutoCloseFollowUpScheduler.java).

Регрессия проверяется на отдельной PostgreSQL: исходная блокировка,
rollback/повтор, отсутствие дублирования задачи и возврат JDBC leases.
Рабочие пулы/constraints не ослабляются для обхода дефекта.
