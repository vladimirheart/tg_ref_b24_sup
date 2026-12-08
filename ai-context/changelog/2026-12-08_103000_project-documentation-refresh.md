# Самостоятельная актуальная документация проекта

Время:08.12.2026,10:30 МСК. Задача:01-351, статус🟣.

Промт пользователя: «обнови всю документацию проекта. блок ai-context не интересен и не должен фигурировать в доках проекта».

Baseline/head/origin_main:1089a353d384104b90914df14c2921f02834c4e0.

Обновлены все94 исходных Markdown/README проекта, добавлены полный каталог,
operator/access/development/release/transaction guides и generated ENV reference.
Текущие source contracts отделены от исторических audit/roadmap/UI notes/SQLite
snapshots; проектные документы не зависят от служебных ссылок. Сохранены guard
semantics подробных backup/credential/storage процедур. Runtime/code/DB не менялись.
Выявлен и задокументирован фактический VK edge/static compatibility gap;
OSIV true и pool defaults приведены по source, без выдачи прежних планов за реализацию.

Проверки:101 Markdown+6 reference artifacts,1092 local links,local anchors,
JSON/fences/text/catalog completeness/ENV reproducibility GREEN; Python AST и
git diff --check GREEN. Точные файлы/hash/source apply state — в external evidence
docs-351-20261208; перенос осуществляется guarded exact-byte apply после validation.
Source apply проверяется отдельно от sandbox. Staged/committed/pushed/deployment/
migration/backfill/provider mutations=false. Ручная приёмка=false.

## Изменённые project files

- `README.md`
- `docs/ARCHITECTURE_AUDIT_2026-04-08.md`
- `docs/ARCH_UI_REFACTORING_ROADMAP_2026-04-15.md`
- `docs/BOT_RUNTIME_CONTRACT.md`
- `docs/CURRENT_PROJECT_DOCUMENTATION.md`
- `docs/EXEC_SUMMARY_ARCHITECTURE_AUDIT.md`
- `docs/IGUANA_DATA_LIFECYCLE_AND_STORAGE_STRATEGY.md`
- `docs/IGUANA_PROJECT_GUIDE.md`
- `docs/IGUANA_TRANSFER_WINDOWS.md`
- `docs/OOP_ARCHITECTURE_OVERVIEW.md`
- `docs/POSTGRESQL_FIRST_READINESS_CLOSEOUT.md`
- `docs/POSTGRESQL_FULL_PRODUCTION_GAP_AUDIT.md`
- `docs/README.md`
- `docs/REFACTORING_PLAN_2026.md`
- `docs/SOURCE_LAYOUT_POLICY.md`
- `docs/SQLITE_BOOTSTRAP_PERIMETER.md`
- `docs/UI_PREFERENCES_OWNERSHIP.md`
- `docs/access-control.md`
- `docs/ai_agent_uiux_changes_plan.md`
- `docs/ai_dialog_agent_plan.md`
- `docs/ai_solution_memory_editing.md`
- `docs/architecture/node-regression-audit-331.md`
- `docs/architecture/recovery-archive.md`
- `docs/architecture/settings-modules.md`
- `docs/architecture/transaction-boundaries.md`
- `docs/bitrix24_iiko_discount_automation.md`
- `docs/configuration.md`
- `docs/conversation_flow.md`
- `docs/database-paths.md`
- `docs/database_distribution.md`
- `docs/db/bot_database_schema.sql`
- `docs/db/er-diagram.mmd`
- `docs/db/migration-guide.md`
- `docs/db/sqlite-target-topology.md`
- `docs/db/tickets_schema.sql`
- `docs/db/users_schema.sql`
- `docs/development.md`
- `docs/docker-production-contour.md`
- `docs/environment_variables.md`
- `docs/integration-contract-hardening.md`
- `docs/java25-upgrade-validation.json`
- `docs/java25-upgrade.md`
- `docs/java_bot.md`
- `docs/max_bot_setup.md`
- `docs/observability-baseline.md`
- `docs/operator-guide.md`
- `docs/reference/environment-catalog.md`
- `docs/release-notes.md`
- `docs/runbooks/access-recovery-attention.md`
- `docs/runbooks/ai-data-boundaries.md`
- `docs/runbooks/alertmanager-incident-delivery.md`
- `docs/runbooks/automatic-bot-infrastructure.md`
- `docs/runbooks/child-transport-isolation.md`
- `docs/runbooks/common-system-access.md`
- `docs/runbooks/docker-production-edge-deploy.md`
- `docs/runbooks/feedback-delivery-recovery.md`
- `docs/runbooks/legacy-static-bot-emergency.md`
- `docs/runbooks/legacy-support-chat-delivery.md`
- `docs/runbooks/max-linked-questionnaire-media.md`
- `docs/runbooks/message-upload-errors.md`
- `docs/runbooks/panel-only-operator-actions.md`
- `docs/runbooks/persisted-credential-migration-status.md`
- `docs/runbooks/persisted-credential-rotation-apply.md`
- `docs/runbooks/postgresql-cutover-rehearsal.md`
- `docs/runbooks/postgresql-production-contour.md`
- `docs/runbooks/postgresql-query-diagnostics.md`
- `docs/runbooks/production-backup-recovery.md`
- `docs/runbooks/production-e2e-smoke.md`
- `docs/runbooks/production-launch-checklist.md`
- `docs/runbooks/production-observability-contour.md`
- `docs/runbooks/questionnaire-runtime-recovery.md`
- `docs/runbooks/runtime-deployment-roles.md`
- `docs/runbooks/shared-config-runtime-storage.md`
- `docs/runbooks/shared-work-access.md`
- `docs/runbooks/sse-child-pools.md`
- `docs/runbooks/storage-legacy-purge-and-rollback.md`
- `docs/runbooks/workspace_v1_rollback.md`
- `docs/runtime-async-command-boundary.md`
- `docs/runtime-deployment-roles.md`
- `docs/runtime-startup-ownership.md`
- `docs/settings-access-audit-2026-11-12.md`
- `docs/settings_page_gap_audit.md`
- `docs/sqlite_schema_snapshot.md`
- `docs/support-systems-monitoring-roadmap.md`
- `docs/target-production-architecture-plan.md`
- `docs/ui/dialogs-server-pagination-01-282.md`
- `docs/ui/incident-concrete-problems-r14.md`
- `docs/ui/incident-credentials-priority-r15.md`
- `docs/ui/incident-descriptions-r13.md`
- `docs/ui/incident-diagnostic-noise-r17.md`
- `docs/ui/incident-idle-checkpoint-policy-r18.md`
- `docs/ui/incident-multiline-r20.md`
- `docs/ui/incident-related-objects-r19.md`
- `docs/ui/incident-worker-identity-r16.md`
- `docs/ui/incidents-workbench-r12.md`
- `docs/ui/neutral-ops-consistency-r9.md`
- `docs/ui/neutral-ops-feedback.md`
- `docs/ui/neutral-ops-home-notes-r10.md`
- `docs/ui/neutral-ops-incident-notifications-r11.md`
- `docs/ui/neutral-ops-qa.md`
- `docs/ui/refined-palettes.md`
- `docs/ui_ux_audit.md`
- `docs/vk_bot_setup.md`
- `docs/windows_setup.md`
- `java-bot/bot-feedback-acceptance/README.md`
- `temp-recovery/README.md`
- `tools/check-project-docs.py`
- `tools/update-environment-docs.py`

Отдельно изменены task-list/detail01-351 и создан этот append-only changelog.
Исторические changelogs, diagnostic log, vendor README и recovery manifest не переписывались.
