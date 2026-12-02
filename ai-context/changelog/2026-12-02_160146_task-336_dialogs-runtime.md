# 01-336 — Два изменения диалогов применены в работающей панели

Дата: 02.12.2026 16:01 МСК.

Пользовательский промт (дословно): «в репо пришли 2 изменения - примени их».

Fresh fetch подтвердил HEAD=origin/main:
8dd6ea869259099742b947dd15e1ce4c059ead72, source/index clean.
Два новых относительно 01-333 коммита уже присутствовали в checkout:
463f9b524 (01-334 — выбор сотрудников, передача/переоткрытие) и
8dd6ea869 (01-335 — поздние ответы/черновики).
Функциональный source не менялся в этом шаге.

Detached build/checks текущей ревизии: Java 263/263, Node 262/262,
browser 59/59 (42 context, 12 viewport/theme, 5 picker), skips/errors=0.
Использованы actual MVC HTML/production assets и отдельная PostgreSQL.
Package, Java17, Bootstrap SRI, JAR resources GREEN.
Полный repository Java suite и реальные provider sends не запускались.

Обновлён только panel-web в текущей Windows/Docker Desktop сессии:
iguana-panel:dialogs-8dd6ea8-r336-20261202,
sha256:5fd972e270dd888ef5534343c24c207a882ac5d4d44ac4d41ac8537d25e76193,
container c5cd1fc075fc65bc498e1a6a050c17d5b2f78013c177b98a5c5316c554e103be.
Healthy, startup ERROR=0, JAR hash совпал; readiness/login через Nginx :8080=200.
Восемь изменённых static assets совпали с JAR по HTTP SHA-256.
Env/mounts сохранены. Worker, bot-runner, Nginx, PG и Flyway schema110/fingerprints
сохранены. Боты не перезапускались; migrations/backfill/replay/NetBox не выполнялись.

Fresh dump проверен pg_restore --list; конфигурация rollback сохранена.
Rollback image media-limits-9e4a2ae-r333-20261202,
sha256:2ecc008cd5593448fe06d7405c586928afdf3b1156d09860a30ff60af4d7d703.
Проверены наличие image и image-only Compose rollback; реальный rollback не запускался.
Рабочая БД не восстанавливалась и не изменялась диагностическими командами.

Изменённые project files только metadata: task-list, task-details/01-336,
эта append-only запись. Сначала sandbox; тот же patch затем под clean/content/
HEAD/origin/index guards в main, без stage/commit/push. Статус 🟣, приёмки ещё нет.
Артефакты, отчёты, backup/config, deploy.py, metadata guard/review-commit.ps1:
C:/1C/backup/deploy-feedback-4ca73f33b-20261119/dialogs-8dd6ea8-r336-20261202.
