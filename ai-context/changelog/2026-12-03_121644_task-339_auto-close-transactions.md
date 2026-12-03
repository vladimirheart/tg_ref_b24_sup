# 01-339 — Устранение self-deadlock автозакрытия и ожидание действий диалога

Дата:03.12.2026 12:16 МСК. Статус:🟣 ожидается ручная приёмка.

Промт пользователя:

> - при "взять диалог себе" возвращает "Истекло время ожидания ответа сервера. Результат действия не подтвержден. Проверьте карточку перед повтором."
> - при добавлении сотрудника к диалогу возвращает "Не удалось загрузить или изменить участников (504)."
> 
> всё тестировал в диалоге "ticketId=da051bce-cbc9-38f7-bc49-4206baa6da98&channelId=2"
> 
> да, и нет состояния ожидания при выполнении запроса, хотябы крутящееся колёсико, как это сделано на запуске\перезапуске ботов
> 
> и вообще, меня потом какого-то хрены выкинуло (примерно в 08:48 по UTC+3), хотя сессия длилась минут 10. и панель рухнула. по мини-диагностике Hikari были заняты все 15 соединений. ops-worker · PID 337307
> 
> Незавершённая транзакция — корневая блокировка. это уже межтранзакционный self-deadlock при автоматическом закрытии обращений.
> 
> Подтверждённый production-инцидент:
> 
> - DialogAutoCloseSchedulerService выполняет автозакрытие во внешней транзакции.
> - DialogAutoCloseFollowUpTaskService использует PROPAGATION_REQUIRES_NEW.
> - PanelTaskService создаёт связь в task_links.
> - Внешняя транзакция PID 337307 оставалась idle in transaction почти 16 часов.
> - Вложенная транзакция PID 337283 ожидала INSERT INTO task_links.
> - Заблокировано 15 соединений, web-пул Hikari полностью исчерпан.
> - Точечный pg_cancel_backend(337283) восстановил весь контур.
> 
> Исправить транзакционные границы так, чтобы создание follow-up задачи не ожидало блокировку собственной незавершённой внешней транзакции. Рассмотреть выполнение после успешного commit автозакрытия с сохранением гарантий доставки и идемпотентности.
> 
> Сохранить функциональность автозакрытия, создания задач, проверки прав, scope, owner identity и feedback provenance.
> 
> Обязательно воспроизвести дефект на изолированной PostgreSQL, получить baseline RED и regression GREEN после исправления. Проверить rollback, повторное выполнение, отсутствие дублирования задач и освобождение JDBC-соединений.
> 
> Не увеличивать JDBC-пулы и не ослаблять ограничения БД ради обхода дефекта.

Уточнение о продолжении: «ты остановил работу из-за доступа. доступ восстановлен. продолжи с места остановки».

Fresh baseline HEAD=origin/main=5709623e05110bd7caffa1c63b7bb7177469827a, checkout/index clean.
Сообщённый пользователем production cancel зафиксирован как уже выполненный шаг;
его не повторяли. Старые sibling tasks337/338 сохраняют статус ручной приёмки.

Настоящая PostgreSQL16, full111 migrations: baseline RED с FK transactionid wait,
pid128 blocked_by127, Hikari2/2 и TimeoutException. Fixture воспроизводит entity UPDATE
с unique-key channel_id и реальный V84 feedback trigger; production PID не отменялись.

Вместо синхронного REQUIRES_NEW создания task сохраняется постоянное поручение V112
в transaction закрытия. Worker после commit создаёт task/links/members/audit и DONE
в одной transaction/connection. SKIP LOCKED, UNIQUE(public ID,close number), immutable
source/payload/epoch/numeric owner и retry сохраняют поручение после rollback/restart
и не дублируют задачу. PanelTaskService сохраняет проверки прав и source scope,
дополнительно запрещая rebind frozen account. Внешнего I/O в transaction нет.
Добавлен явный JPA flush перед JDBC feedback/intent snapshots.
Существующие FK/V84 provenance, Hikari и session policy не ослаблялись.

Take/add/remove/reassign и загрузка списков получили spinner/aria-busy и защиту
от второго клика/late cleanup. Для icon-only кнопки прежняя иконка скрыта на время
ожидания. При504 mutation результат назван неподтверждённым; автоповторов нет.
Изменены scheduler/follow-up/task services, новая queue/scheduler/V112, JS/template,
targeted tests/browser harness и правило16. Functional scope19 files; с changelog20.

GREEN:229 targeted Java,279 Node,4 actual-MVC browser группы desktop/mobile light/dark.
Проверены полный JPA close rollback (history/active/feedback/intent), rollback частичной
task/DONE, retry/restart/повторы/concurrency, scope/rights/frozen owner, no duplicate,
возврат соединений и отсутствие idle-in-transaction. Package/Java17/JAR assets GREEN.
Полный Java suite и provider test sends не выполнялись. RED fixture/harness logs сохранены;
guards/assertions не ослаблялись для GREEN.

Loki08:40–09:00 МСК:363 pool exhaustion messages в1623 подходящих строках старого web log.
Выборка auth/session08:45–08:52 ограничена2000 matches и включает stack traces;
отдельная причина logout08:48 не доказана. SessionAuthorityFilter возвращает503
при ошибке БД без явного revoke. Таймауты/политику сессии не меняли.

В текущей Windows/Docker Desktop сессии: fresh pg_dump/restore-list и exact config/env
guards; V112 один раз, прежние111 Flyway fingerprints неизменны, backfill отсутствует.
Обновлены только worker/web на iguana-panel:autoclose-5709623-r339-20261203,
sha256:0386ba7068f9b49eaaabc7ef81810f28f5176e8d285fa9dc7e59f929f1498016.
Обе роли healthy, :8080 readiness200, static assets exact JAR; long blocks0, queue empty
в post-deploy snapshot. Bot-runner/3children, Nginx иPG identities/config сохранены.
Реальные dialog mutations/replay/NetBox/provider test sends не выполнялись.

Old image сохранён: backend-5709623e0511-20261203-105843,
sha256:0aa86324e1998575a888835cd04a9c8c2e241aa300cb78a348064704bfdd9f36.
Web-only rollback сохраняет новый worker/queue; worker rollback возвращает известный
дефект, предпочтителен fix-forward. DB restore/drop и rollback не выполнялись.
Точные identities и acceptance — ai-context/tasks/task-details/01-339.md.

Артефакты: C:/1C/backup/deploy-feedback-4ca73f33b-20261119/autoclose-5709623-r339-20261203.
Source/test reports/screenshots, runtime/image/JAR/backup/config/rollback и guarded
review-commit.ps1 сохранены вне checkout.
source_applied=true; staged/committed/pushed=false; ручная приёмка не получена.
