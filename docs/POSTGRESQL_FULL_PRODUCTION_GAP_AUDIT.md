# PostgreSQL Full Production Gap Audit

> **Исторический документ: ранний PostgreSQL gap audit.** Статус проверен 08.12.2026.
> Сохранены оценки, варианты и результаты исходного среза; они не описывают
> текущую установку. Старые SQLite/JDK/role/retention инструкции не применять
> к рабочему контуру. Пункты плана не считаются выполненными по этому тексту.
> Актуальное состояние: [обзор](CURRENT_PROJECT_DOCUMENTATION.md); выпуск: [runbook](runbooks/production-launch-checklist.md).

Документ фиксирует фактический gap между текущим состоянием репозитория после `01-181`/`01-182` и целевым production contour, где система живёт на canonical `PostgreSQL` с backend-owned transport boundary.

Актуально на `2026-08-24`.

> **Статус:** исторический gap snapshot. Текущий SQL/runtime contract определяется принятыми позднейшими задачами, включая `01-277`, и является PostgreSQL-only.

## 1. Что уже закрыто

- fresh `PostgreSQL-first` запуск проекта подготовлен;
- основные active runtime-path `Telegram` / `VK` / `MAX` уже смещены к backend-owned boundary;
- bot-side task/follow-up fallback больше не живёт как production-like bean-layer в `rabbitmq`-контуре;
- `java-bot` не должен владеть production schema в external PostgreSQL path;
- RabbitMQ уже начал использоваться как реальный transport boundary для части live flows.
- `java-bot` в `rabbitmq` contour больше не должен молча откатываться в local `JPA/SQLite` business-path, если internal panel API для ticket/channel/feedback/blacklist операций не настроен.
- отдельные `settings.db`, `bot_runtime.db`, `clients.db`, `knowledge_base.db`, `objects.db`, `panel_identity.db` и `monitoring.db` больше не висят как production-like Spring datasource graph в external PostgreSQL runtime;
- legacy `bot-<channelId>.db` выведен из live topology и переведён в backend-owned consolidation/import path;
- canonical incident domain реализован на backend-owned storage:
  - `incidents`;
  - `incident_relations`;
  - `incident_events`;
  - `incident_watchers`;
  - `incident_routes`;
- dialogs/tasks/object passports уже умеют читать incident summaries из canonical backend contour.
- Redis lease coordination и object-storage readiness уже входят в canonical PostgreSQL runtime contract;
- transport contour получил operator-facing ops слой:
  - analytics/API surface для inbox/outbox/checkpoints/incidents;
  - ручные replay/requeue действия;
  - automatic signal-incident monitoring для transport degradation.
- incident routes больше не являются только metadata:
  - появился durable `incident_route_delivery_outbox`;
  - delivery работает через leased dispatcher и retry semantics;
  - incident details возвращают latest route delivery snapshot для operability/replay.
- transport/integration operability теперь уже глубже базового replay/requeue:
  - manual replay/requeue/checkpoint actions пишутся в canonical `integration_transport_operation_log`;
  - incident workbench показывает transport alerts, recovery audit trail и ticket-scoped transport debug;
  - stale runtime checkpoints поднимаются отдельным signal incident, а не теряются внутри общего backlog summary.
- transport observability теперь включает не только current-state snapshot, но и исторический pressure слой:
  - added durable `integration_transport_health_snapshots`;
  - analytics transport dashboard показывает trend summary, recent snapshots и recent recovery operations;
  - sustained transport pressure поднимается отдельным signal incident, если unhealthy состояние держится несколько snapshot-циклов подряд.
- финальный audit background/live coordination выполнен:
  - instance-local round-robin cursors в assignment/auto-assign больше не определяют live routing decisions;
  - SLA escalation webhook cooldown переведён в shared coordination layer;
  - локальные UI/diagnostic loops и explicit local-control invariants вынесены в отдельный production runbook.
- `java-bot` ingress ownership дополнительно дожат на bot-side runtime:
  - `Telegram`, `VK`, `MAX` long-poll ingress теперь используют shared Redis-based lease contract;
  - bot-side background jobs для `VK`/`MAX` больше не завязаны на implicit ingress-owner side effects и идут через shared job leases;
  - `VK`/`MAX` webhook question-flow session state externalized в shared bot session store, поэтому webhook path больше не должен требовать single-owner `409` gating.
- operator-facing runbook под фактический contour теперь зафиксирован в `docs/runbooks/postgresql-production-contour.md`.

## 2. Что ещё не даёт считать проект PostgreSQL-only production system

### 2.1. SQLite compatibility perimeter всё ещё существует

Проект уже не живёт на multi-SQLite production wiring, но explicit compatibility perimeter всё ещё остаётся:

- `application-sqlite.yml` и `APP_DB_MODE=sqlite`;
- lazy bootstrap/helpers вокруг local SQLite path;
- legacy import/consolidation flows для старых `*.db`;
- SQLite-specific migrations/tests/dev runbooks.

Это допустимо как transitional/dev/import perimeter, но не является финальным production contour.

### 2.2. Runtime infra contour в базовом виде уже собран, но operational maturity ещё не финализирована

Основной незакрытый gap уже не в datasource split и не в отсутствии infra-компонентов, а в последних residual invariants:

- Redis lease coordination и shared counter/cooldown coordination уже внедрены для shared schedulers/watchers/live routing decisions;
- MinIO/S3-compatible object storage уже стал обязательной readiness boundary для PostgreSQL contour, но compatibility/local perimeter ещё остаётся для dev/import режимов;
- RabbitMQ-first transport model уже materially жёстче, включая producer outbox, consumer scaling, delivery ledger и panel-side replay/requeue ops;
- главный remaining live-flow gap сместился ещё уже:
  - long-poll ingress ownership уже coordinated;
  - webhook/session-sharing layer для `VK`/`MAX` уже externalized;
  - richer operability, replay/debug surface и transport history/trend observability слой уже materially расширены;
  - remaining scope теперь больше про ещё более глубокую end-to-end observability/reporting, worker-debug maturity и внешние alerting integrations.

### 2.3. Bootstrap всё ещё сохраняет SQLite compatibility mode

После стартового среза `01-183` first-run bootstrap больше не должен молча откатываться в SQLite при недоступном Docker, но SQLite compatibility mode всё ещё существует как явный override.

Это уже лучше, чем normal fallback-path, но всё ещё не финальная цель, где живой проект полностью мыслится через canonical PostgreSQL contour и SQLite остаётся только в test/import/legacy compatibility ролях.
Дополнительно one-time import/recovery из legacy SQLite уже переведён в explicit opt-in и больше не должен автоматически стартовать в каждом PostgreSQL runtime только из-за присутствия старых `*.db` файлов рядом с репозиторием.

### 2.4. Documentation и compatibility perimeter всё ещё несут transitional topology

Код уже ушёл дальше старой multi-SQLite/local-disk модели, и основной production runbook для фактического contour теперь добавлен. Remaining documentation debt уже уже и в основном связан с постепенной синхронизацией старых reference-доков:

- `docs/database_distribution.md`;
- `docs/database-paths.md`;
- `docs/environment_variables.md`;
- SQLite/local compatibility runbooks и migration references.

Ключевой operator-facing closeout теперь вынесен в `docs/runbooks/postgresql-production-contour.md`, но часть older reference docs всё ещё несёт более transitional narrative, чем реальный live contour.

### 2.5. Incident module есть в backend contour, но ещё не закрывает весь operator/ops слой

Canonical incident domain на backend-owned storage уже появился, operator-facing workbench тоже реализован. Remaining scope по incident-теме теперь уже заметно уже:

- richer signal ingestion / automatic incident creation beyond the current transport monitor and linked domain reads;
- более глубокая incident reporting / analytics поверх уже собранного workbench и route delivery contour.

## 3. Что должно стать next production scope

### 3.1. Canonical PostgreSQL consolidation

- удерживать уже достигнутую консолидацию как invariant;
- продолжать вычищать только те SQLite helper-paths, которые ещё могут быть ошибочно приняты за live contour;
- закрыть final schema ownership через Flyway/PostgreSQL для новых production-domain расширений.

### 3.2. Final transport/backend ownership

- довести active worker flows до queue/API boundary;
- исключить прямой доступ integration workers к business DB;
- оставить local runtime state только как technical/per-channel contour, если он реально нужен.

### 3.3. Infra contour

- удержать Redis/RabbitMQ/object-storage contract как invariant production contour;
- удерживать уже закрытый multi-instance audit как invariant и не возвращать instance-local shared decision state;
- довести alerting/reporting/observability слой до end-to-end production maturity там, где это ещё нужно.

### 3.4. Incident module

- signal -> incident model и richer automation;
- production analytics/reporting для incident operations.

## 4. Практический вывод

После `01-181`..`01-183` проект находится в состоянии:

- `PostgreSQL-first readiness`: да;
- `backend-owned main runtime path`: да для canonical production contour;
- `canonical incident backend domain`: да, operator-facing и delivery/diagnostics слой реализованы;
- `integration worker direct business DB access`: отсутствует в production `worker + rabbitmq` contract;
- `full canonical production contour`: да на уровне code/runtime-contract при выполнении production invariants `PostgreSQL + Redis + RabbitMQ + S3-compatible storage + isolated worker`;
- `explicit SQLite/JDBC/local_fs compatibility perimeter`: остаётся только как dev/import/bootstrap compatibility и не считается production-ready.

Следующий scope после ручного acceptance `01-183` — отдельные enhancements reporting/alerting/forensics/observability, а не продолжение базовой миграции production contour.

## Update 2026-08-24 — worker DB isolation v35

Финальный criterion-by-criterion audit после production-readiness v34 выявил конкретный remaining blocker: `spring-panel` всё ещё передавал дочерним `java-bot` процессам canonical `SPRING_DATASOURCE_*`, а `EngagementTasks.dispatchOperatorNotifications()` выполнял scheduled `NotificationRepository.count()` даже в `rabbitmq` режиме.

v35 закрывает этот ownership gap:

- production `rabbitmq` child contract теперь явно использует `APP_DB_MODE=worker`;
- panel явно передаёт child `APP_INTEGRATION_TRANSPORT_MODE=rabbitmq`, а не полагается на случайное наследование OS env;
- перед `ProcessBuilder.start()` удаляются inherited canonical PostgreSQL credentials и legacy business SQLite paths;
- `worker` mode игнорирует любые inherited external datasource settings ещё на resolver boundary;
- worker поднимает только пустой временный per-process SQLite DataSource в системной temp-директории; business schema и legacy triggers туда намеренно не инициализируются, чтобы accidental DB path fail-closed;
- legacy operator-notification scheduler больше не касается repository в `rabbitmq` режиме;
- regression tests фиксируют env isolation, worker datasource isolation и scheduler no-DB behavior.

После runtime smoke этого slice нужен ещё один финальный audit `01-183`. Документ пока сознательно не объявляет full closeout до проверки фактического запуска bot child в `worker + rabbitmq` режиме.

## Final closeout audit 2026-08-24 — v37

Повторный repo audit после v35/v36 не выявил оставшихся code-level blockers для canonical production contour.

Финальная граница трактуется так:

- наличие SQLite/JDBC/local filesystem compatibility кода само по себе не является production dependency;
- production contour считается валидным только когда operator readiness возвращает `ready`;
- PostgreSQL mode не должен считаться production-ready при `jdbc` transport, недоступном Redis, не-S3 object storage, RabbitMQ/DLQ degradation или unresolved incident delivery;
- java-bot production child обязан быть `worker + rabbitmq` и не иметь canonical datasource credentials;
- deeper external alerting, richer reporting и дополнительные worker-forensics являются последующими enhancement-задачами.

Поэтому `01-183` может перейти в статус `🟣` — AI implementation/audit complete, ожидается ручной production smoke пользователя перед переводом в `🟢`.
