# Автозакрытие и follow-up задачи

Действует с 01-339.

- Закрытие, интервалы, системная история, outbox закрытия и provenance запроса
  оценки остаются одной транзакцией. JPA flush предшествует JDBC snapshots.
- В этой транзакции только сохранять постоянное поручение follow-up. Нельзя
  синхронно ждать REQUIRES_NEW, который ссылается на изменённый ticket через FK.
  Hibernate UPDATE затрагивает unique-key channel_id; это воспроизводит ожидание
  task_links собственного незавершённого внешнего transaction.
- Поручение фиксирует canonical user/raw/public/scope/business/channel, номер
  закрытия, resolved_at, feedback_context_epoch, numeric account и payload.
  UNIQUE(public ID, closure number) не позволяет повторить одну и ту же задачу.
  Новое закрытие после переоткрытия — отдельное поручение. Историю не backfill.
- Worker читает только committed поручения. FOR UPDATE SKIP LOCKED, создание
  task/links/members/audit и DONE marker — одна транзакция на одном соединении.
  В ней нет внешнего I/O. Rollback/crash сохраняет поручение для retry.
- Проверять текущие права shared work и чтения ticket, exact frozen account и
  неизменный owner/provenance; stale grants/login не разрешают сменить адресата.
  Ошибка оставляет PENDING с backoff, не отменяя уже committed закрытие.
- Background lock/statement timeout ограничивает одну попытку; не увеличивать
  Hikari и не убирать FK/provenance ограничения для обхода блокировок.
- Интеграционная регрессия использует настоящую PostgreSQL, FK/provenance trigger
  и JPA lifecycle; проверяет rollback, retry/restart, concurrency, отсутствие дублей
  и возврат JDBC-соединений. Real clients/provider sends для проверки не нужны.
