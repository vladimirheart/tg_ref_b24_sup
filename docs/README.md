# Документация Iguana

Документы проверены по исходникам **08.12.2026**, ревизия
`1089a353d384104b90914df14c2921f02834c4e0`.
README и текущие руководства описывают контракт кода. Установленные images,
флаги, credentials и состояние БД проверяются в конкретной среде отдельно.

Начните с [обзора](CURRENT_PROJECT_DOCUMENTATION.md),
[работы оператора](operator-guide.md), [карты прав](access-control.md)
или [установки](IGUANA_PROJECT_GUIDE.md). Для рабочего обновления используйте
[порядок выпуска](runbooks/production-launch-checklist.md).

Пользовательские руководства проверены отдельно на **22.12.2026**:
[работа с панелью](operator-guide.md) и
[управление панелью](panel-administration.md). В них есть карта разделов,
пошаговые действия, права, каналы, AI, отчёты и разбор ошибок.

Отдельный срез от 10.12.2026: [анализ архитектуры и функционала](audits/project-architecture-functionality-2026-12-10.md).
[Подготовленные исправления и проверка](audits/audit-remediation-2026-12-10.md).
[Продолжение аудита: боты, фоновые задания и проверяемый выпуск](audits/audit-followup-2026-12-14.md).
[Рабочая миграция V114 и включение исправления](audits/rollout-2026-12-15.md).
[Скорость списка диалогов и сопоставимая нагрузка](audits/dialog-list-performance-2026-12-15.md).
[Стоимость чтения диалогов и реестра](runbooks/dialog-read-cost.md).

## Как читать каталог

- Текущие руководства и runbooks описывают поддерживаемое поведение и проверки.
- Исторические аудиты, планы и отчёты сохраняют контекст исходного среза.
  Их версии, команды и результаты не считаются текущим состоянием.
- Стратегии хранения/roadmap не включают автоматическое удаление или rollout.
- Политика доступа и безопасного повтора проверяется сервером; UI, timeout
  и старый GREEN не заменяют текущую авторизацию или provider receipt.

## Начало работы и интерфейс

| Документ | Файл |
| --- | --- |
| [Права доступа](access-control.md) | `access-control.md` |
| [Обзор Iguana](CURRENT_PROJECT_DOCUMENTATION.md) | `CURRENT_PROJECT_DOCUMENTATION.md` |
| [Разработка и проверка изменений](development.md) | `development.md` |
| [Установка и сопровождение Iguana](IGUANA_PROJECT_GUIDE.md) | `IGUANA_PROJECT_GUIDE.md` |
| [Перенос Iguana на другую Windows-машину](IGUANA_TRANSFER_WINDOWS.md) | `IGUANA_TRANSFER_WINDOWS.md` |
| [Обновление существующей установки: Java 25 / Spring Boot 4.2](java25-upgrade.md) | `java25-upgrade.md` |
| [Настройка MAX-канала](max_bot_setup.md) | `max_bot_setup.md` |
| [Работа оператора в панели](operator-guide.md) | `operator-guide.md` |
| [Управление панелью: сотрудники, каналы и автоматизация](panel-administration.md) | `panel-administration.md` |
| [Изменения текущей линии Iguana](release-notes.md) | `release-notes.md` |
| [Настройка VK-канала](vk_bot_setup.md) | `vk_bot_setup.md` |
| [Задержки Telegram и доставка оценки](runbooks/telegram-delivery-recovery.md) | `runbooks/telegram-delivery-recovery.md` |
| [Запуск на Windows](windows_setup.md) | `windows_setup.md` |

## Конфигурация и справочники

| Документ | Файл |
| --- | --- |
| [Редактирование AI Solution Memory](ai_solution_memory_editing.md) | `ai_solution_memory_editing.md` |
| [Автоматизация Bitrix24 + iiko](bitrix24_iiko_discount_automation.md) | `bitrix24_iiko_discount_automation.md` |
| [Конфигурация Iguana](configuration.md) | `configuration.md` |
| [Пути к данным и runtime-каталогам](database-paths.md) | `database-paths.md` |
| [Данные и хранилища](database_distribution.md) | `database_distribution.md` |
| [Миграции PostgreSQL](db/migration-guide.md) | `db/migration-guide.md` |
| [Переменные окружения](environment_variables.md) | `environment_variables.md` |
| [Каталог переменных окружения](reference/environment-catalog.md) | `reference/environment-catalog.md` |
| [Права страниц и блоков настроек](settings-access-audit-2026-11-12.md) | `settings-access-audit-2026-11-12.md` |
| [Оформление Iguana: палитры и режимы](ui/refined-palettes.md) | `ui/refined-palettes.md` |
| [Матрица единого интерфейса — проект стандарта](ui/interface-standard-matrix.md) | `ui/interface-standard-matrix.md` |
| [UI Preferences Ownership](UI_PREFERENCES_OWNERSHIP.md) | `UI_PREFERENCES_OWNERSHIP.md` |

## Архитектура и разработка

| Документ | Файл |
| --- | --- |
| [Исторические recovery-артефакты](architecture/recovery-archive.md) | `architecture/recovery-archive.md` |
| [Границы модулей настроек и мониторинга](architecture/settings-modules.md) | `architecture/settings-modules.md` |
| [Транзакции автозакрытия и follow-up задач](architecture/transaction-boundaries.md) | `architecture/transaction-boundaries.md` |
| [Контракт backend и ботов](BOT_RUNTIME_CONTRACT.md) | `BOT_RUNTIME_CONTRACT.md` |
| [Жизненный цикл клиентского обращения](conversation_flow.md) | `conversation_flow.md` |
| [Docker-контур Iguana](docker-production-contour.md) | `docker-production-contour.md` |
| [Контракт интеграций и ошибок доставки](integration-contract-hardening.md) | `integration-contract-hardening.md` |
| [Сборка Java-ботов](java_bot.md) | `java_bot.md` |
| [Iguana Observability Baseline](observability-baseline.md) | `observability-baseline.md` |
| [Архитектурные границы кода](OOP_ARCHITECTURE_OVERVIEW.md) | `OOP_ARCHITECTURE_OVERVIEW.md` |
| [Роли процессов и масштабирование](runtime-deployment-roles.md) | `runtime-deployment-roles.md` |
| [Владелец startup-операций](runtime-startup-ownership.md) | `runtime-startup-ownership.md` |
| [Source layout policy](SOURCE_LAYOUT_POLICY.md) | `SOURCE_LAYOUT_POLICY.md` |
| [Граница исторических SQLite-данных](SQLITE_BOOTSTRAP_PERIMETER.md) | `SQLITE_BOOTSTRAP_PERIMETER.md` |

## Эксплуатационные процедуры

| Документ | Файл |
| --- | --- |
| [Восстановление доступа и ожидающие действия](runbooks/access-recovery-attention.md) | `runbooks/access-recovery-attention.md` |
| [Границы данных и автоответов AI](runbooks/ai-data-boundaries.md) | `runbooks/ai-data-boundaries.md` |
| [Alertmanager -> Iguana incident delivery](runbooks/alertmanager-incident-delivery.md) | `runbooks/alertmanager-incident-delivery.md` |
| [Автоматическая подготовка инфраструктуры ботов — 01-288](runbooks/automatic-bot-infrastructure.md) | `runbooks/automatic-bot-infrastructure.md` |
| [Восстановление процесса бота](runbooks/bot-process-recovery.md) | `runbooks/bot-process-recovery.md` |
| [Изоляция транспортных доступов child-ботов](runbooks/child-transport-isolation.md) | `runbooks/child-transport-isolation.md` |
| [Доступ к инцидентам и системным уведомлениям](runbooks/common-system-access.md) | `runbooks/common-system-access.md` |
| [Публичный Nginx и внутренний вход](runbooks/docker-production-edge-deploy.md) | `runbooks/docker-production-edge-deploy.md` |
| [Разбор доставки запроса оценки](runbooks/feedback-delivery-recovery.md) | `runbooks/feedback-delivery-recovery.md` |
| [Legacy static bot emergency runbook](runbooks/legacy-static-bot-emergency.md) | `runbooks/legacy-static-bot-emergency.md` |
| [Уведомления Telegram/VK в служебный чат](runbooks/legacy-support-chat-delivery.md) | `runbooks/legacy-support-chat-delivery.md` |
| [MAX: пересылки и ответы с вложениями](runbooks/max-linked-questionnaire-media.md) | `runbooks/max-linked-questionnaire-media.md` |
| [Загрузка файлов и причины отказов](runbooks/message-upload-errors.md) | `runbooks/message-upload-errors.md` |
| [Операторские действия выполняются в панели](runbooks/panel-only-operator-actions.md) | `runbooks/panel-only-operator-actions.md` |
| [Persisted credential migration status runbook](runbooks/persisted-credential-migration-status.md) | `runbooks/persisted-credential-migration-status.md` |
| [Persisted credential rotation apply runbook](runbooks/persisted-credential-rotation-apply.md) | `runbooks/persisted-credential-rotation-apply.md` |
| [PostgreSQL Cutover Rehearsal](runbooks/postgresql-cutover-rehearsal.md) | `runbooks/postgresql-cutover-rehearsal.md` |
| [PostgreSQL в рабочем контуре](runbooks/postgresql-production-contour.md) | `runbooks/postgresql-production-contour.md` |
| [Диагностика SQL PostgreSQL](runbooks/postgresql-query-diagnostics.md) | `runbooks/postgresql-query-diagnostics.md` |
| [Iguana production backup and recovery contour](runbooks/production-backup-recovery.md) | `runbooks/production-backup-recovery.md` |
| [Функциональная приёмка выпуска](runbooks/production-e2e-smoke.md) | `runbooks/production-e2e-smoke.md` |
| [Выпуск и проверка рабочего контура](runbooks/production-launch-checklist.md) | `runbooks/production-launch-checklist.md` |
| [Iguana production observability contour](runbooks/production-observability-contour.md) | `runbooks/production-observability-contour.md` |
| [Диагностика назначенных вопросников](runbooks/questionnaire-runtime-recovery.md) | `runbooks/questionnaire-runtime-recovery.md` |
| [Эксплуатация отдельных ролей](runbooks/runtime-deployment-roles.md) | `runbooks/runtime-deployment-roles.md` |
| [Shared config runtime storage](runbooks/shared-config-runtime-storage.md) | `runbooks/shared-config-runtime-storage.md` |
| [Доступ к задачам, проектам и Kanban](runbooks/shared-work-access.md) | `runbooks/shared-work-access.md` |
| [SSE и бюджет JDBC-соединений](runbooks/sse-child-pools.md) | `runbooks/sse-child-pools.md` |
| [Legacy media local storage purge and rollback runbook](runbooks/storage-legacy-purge-and-rollback.md) | `runbooks/storage-legacy-purge-and-rollback.md` |

## Исторические аудиты и планы

| Документ | Файл |
| --- | --- |
| [План Изменений: AI Agent + UI/UX Упрощение](ai_agent_uiux_changes_plan.md) | `ai_agent_uiux_changes_plan.md` |
| [План Развития AI-Агента Диалогов](ai_dialog_agent_plan.md) | `ai_dialog_agent_plan.md` |
| [Architecture And UI Refactoring Roadmap](ARCH_UI_REFACTORING_ROADMAP_2026-04-15.md) | `ARCH_UI_REFACTORING_ROADMAP_2026-04-15.md` |
| [Аудит Node checklist и ошибок мессенджеров — 01-331](architecture/node-regression-audit-331.md) | `architecture/node-regression-audit-331.md` |
| [Архитектурный аудит проекта Iguana CRM](ARCHITECTURE_AUDIT_2026-04-08.md) | `ARCHITECTURE_AUDIT_2026-04-08.md` |
| [Историческая модель SQLite](db/sqlite-target-topology.md) | `db/sqlite-target-topology.md` |
| [Резюме исторического архитектурного аудита](EXEC_SUMMARY_ARCHITECTURE_AUDIT.md) | `EXEC_SUMMARY_ARCHITECTURE_AUDIT.md` |
| [Стратегия data lifecycle и масштабируемого хранения Iguana](IGUANA_DATA_LIFECYCLE_AND_STORAGE_STRATEGY.md) | `IGUANA_DATA_LIFECYCLE_AND_STORAGE_STRATEGY.md` |
| [Close-out по PostgreSQL-first readiness для `01-181`](POSTGRESQL_FIRST_READINESS_CLOSEOUT.md) | `POSTGRESQL_FIRST_READINESS_CLOSEOUT.md` |
| [PostgreSQL Full Production Gap Audit](POSTGRESQL_FULL_PRODUCTION_GAP_AUDIT.md) | `POSTGRESQL_FULL_PRODUCTION_GAP_AUDIT.md` |
| [План рефакторинга: Архитектура проекта Iguana](REFACTORING_PLAN_2026.md) | `REFACTORING_PLAN_2026.md` |
| [Workspace v1 rollback runbook (dry-run ready)](runbooks/workspace_v1_rollback.md) | `runbooks/workspace_v1_rollback.md` |
| [Async backend command boundary — pre-compose audit](runtime-async-command-boundary.md) | `runtime-async-command-boundary.md` |
| [Аудит страницы настроек: status after closure](settings_page_gap_audit.md) | `settings_page_gap_audit.md` |
| [SQLite schema snapshot](sqlite_schema_snapshot.md) | `sqlite_schema_snapshot.md` |
| [Support Systems Monitoring Roadmap](support-systems-monitoring-roadmap.md) | `support-systems-monitoring-roadmap.md` |
| [План целевой production-архитектуры Iguana](target-production-architecture-plan.md) | `target-production-architecture-plan.md` |
| [01-282 — серверная пагинация списка диалогов](ui/dialogs-server-pagination-01-282.md) | `ui/dialogs-server-pagination-01-282.md` |
| [Конкретные причины за счётчиками — R14](ui/incident-concrete-problems-r14.md) | `ui/incident-concrete-problems-r14.md` |
| [Учётные данные и приоритет инцидента — R15](ui/incident-credentials-priority-r15.md) | `ui/incident-credentials-priority-r15.md` |
| [Понятные описания инцидентов — R13](ui/incident-descriptions-r13.md) | `ui/incident-descriptions-r13.md` |
| [Ошибки отдельных записей — диагностика, не инцидент: R17](ui/incident-diagnostic-noise-r17.md) | `ui/incident-diagnostic-noise-r17.md` |
| [Отсутствие новых данных не является инцидентом — R18](ui/incident-idle-checkpoint-policy-r18.md) | `ui/incident-idle-checkpoint-policy-r18.md` |
| [Абзацы в технических подробностях и комментариях — R20](ui/incident-multiline-r20.md) | `ui/incident-multiline-r20.md` |
| [Поиск связанного объекта и внешний справочник — R19](ui/incident-related-objects-r19.md) | `ui/incident-related-objects-r19.md` |
| [Конкретные операции и названия задач — R16](ui/incident-worker-identity-r16.md) | `ui/incident-worker-identity-r16.md` |
| [Инциденты и мониторинг — R12](ui/incidents-workbench-r12.md) | `ui/incidents-workbench-r12.md` |
| [Neutral Ops — повторная приёмка R9, 22.10.2026](ui/neutral-ops-consistency-r9.md) | `ui/neutral-ops-consistency-r9.md` |
| [01-281 — правки после визуальной приёмки (R8)](ui/neutral-ops-feedback.md) | `ui/neutral-ops-feedback.md` |
| [Neutral Ops R10 — главная, кнопки диалогов и заметки с фото](ui/neutral-ops-home-notes-r10.md) | `ui/neutral-ops-home-notes-r10.md` |
| [Neutral Ops R11 — сообщения инцидентов без сдвига страницы](ui/neutral-ops-incident-notifications-r11.md) | `ui/neutral-ops-incident-notifications-r11.md` |
| [Neutral Ops — реализация и проверка 01-281](ui/neutral-ops-qa.md) | `ui/neutral-ops-qa.md` |
| [UI/UX аудит панели Iguana](ui_ux_audit.md) | `ui_ux_audit.md` |

## Модульные инструкции и исходные артефакты

| Материал | Назначение |
| --- | --- |
| [README проекта](../README.md) | Краткая точка входа |
| [Feedback acceptance](../java-bot/bot-feedback-acceptance/README.md) | Изолированная транспортная приёмка |
| [Temp recovery](../temp-recovery/README.md) | Указатель исторических снимков |
| [Recovery manifest](architecture/recovery-archive-330.json) | Неизменные пути/hash архивных данных |
| [Java 25 validation](java25-upgrade-validation.json) | Исторический отчёт исходной проверки обновления |
| [users SQL](db/users_schema.sql), [tickets SQL](db/tickets_schema.sql), [bot SQL](db/bot_database_schema.sql) | Исторические SQLite snapshots, не применять к PostgreSQL |
| [ER diagram](db/er-diagram.mmd) | Историческая логическая диаграмма |

Текущая схема определяется [Flyway migrations](../spring-panel/src/main/resources/db/migration/postgresql).
Сырые диагностические логи и сторонние README Maven не входят в руководство проекта.

## Проверка и поддержка

Из корня репозитория:

```powershell
python tools/update-environment-docs.py --check
python tools/check-project-docs.py
```

Проверяются локальные ссылки/anchors, читаемый текст, JSON и code fences,
а также соответствие ENV-каталога tracked source. Внешние URL, поставка image
и функциональные тесты этими командами не проверяются. При изменении кода
обновляйте соответствующий текущий документ; порядок описан в
[руководстве разработчика](development.md).

## Проверенный выпуск и доставка

| Документ | Файл |
| --- | --- |
| [Проверенный выпуск из исходников](runbooks/verified-release.md) | `runbooks/verified-release.md` |
| [Доставка созданного обращения](runbooks/deferred-registration-delivery.md) | `runbooks/deferred-registration-delivery.md` |
