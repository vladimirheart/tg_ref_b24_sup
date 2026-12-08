# Тихая карточка диалога и внутренний composer

Время:2026-12-08T14:06:17.806838+03:00; задача01-352.

Промт пользователя:

подкрути в истории диалога вставку эмодзи. убери надписи "Эмодзи" "частые" "реакции" "Работа" "Вставляются в позицию курсора" и т.д. поле и без этого шумное.
и нужно что-то сделать с "Внутренняя переписка". пока не понятно куда конкретно её переместить, но совершенно точно "Внутренняя переписка · клиент не видит " сделать иконкой а подсказку вынести под тултип и убрать её вообще из хедера (возможно положить иконку рядом с иконкой "шаблоны вопроса"), а выделение сделать не только справа, но и с градиентом заходом в четверть размера поля сверху и снизу

"Шаблоны действий" открываются не как все аккордионы в системе.

Правый блок окна в целом не имеет понятных границы, ну кроме блока метрик.
в "Статус", "Ответсвенного" достаточно отображать иконкой, как и в составе участников. У полей нет понятных границ. в целом создаётся впечатление что текст постоянно съезжает. проверь в сети правила разметок

## Изменения

- У emoji picker удалены видимые headings/groups/help text; единая компактная
  сетка с dedup, названия/keyboard и вставка в selection сохранены.
- Управление внутренней перепиской — icon button рядом с вопросами у client
  composer, общий tooltip/ARIA/unread. Native header скрыт; доступность и badge
  не потеряны. Внутренний close возвращает фокус и сохраняет draft.
- Private panel: primary edge справа и gradient по25% верхнего/нижнего края.
  На mobile раскрытие прокручивает только modal body, send control не обрезается.
- Шаблоны действий — обычный native details/ui-disclosure с common animation,
  без hover/focus open и auto-close timer. Category/question bindings сохранены.
- Sidebar/rail section borders и стабильная grid полей; status/responsible —
  icon/avatar с доступными скрытыми labels и full-name tooltip. Обновление
  состояния использует data-summary-field, не видимый текст.
- SCSS/app.css и version keys изменённых ресурсов согласованы. Обновлены
  operator guide/release notes, владелец UI в rule14 и browser QA.

## Проверки

40 уникальных MVC/Thymeleaf/API cases (5 suites),3 Node cases GREEN.
Actual rendered HTML + production assets:12 Edge/Chromium ×light/dark ×
1440/1280/390; после mobile height исправления дополнительно4 mobile cases.
Проверены emoji selection, native keyboard disclosure, avatar/labels, unread,
private/client isolation, files/paste/drop, drafts, conflict/readonly и scroll.
32 shared styles comparisons с pinned baseline GREEN, без отличий иных страниц.
Source syntax, Sass1.83, git diff --check и docs101/1092 links GREEN.
QA использует loopback fixtures, не реальные чаты/providers.

В sandbox исправлены слишком широкий anchor трансформации и QA innerText:
clip-hidden accessible text не должен считаться видимым. Публичный runtime
facade, category/question обработчики и API assertions сохранены.
До GREEN основной checkout не менялся. Финальные mobile gates проверяют
видимость panel/send button и focus/draft после закрытия.

## Источник и runtime

Baseline/head/origin_main:7c138cfaa6c328901b6d936e2ccf2112a5c3090b.
Source перенесён из detached worktree по exact file/hash guards; Git не staged.
Выпущена только panel-web, tag `iguana-panel:ui-352-7c138cfa-20261208`,
image `sha256:20005595f12a43322f94bb317366f87700b0681bbdee924e5ddba4029b854601`, container `2069b3dadcb704e75c15b154806e8d5877adfdc946c67ebab4e547acea119914`.
JAR SHA256:bd43bfb5af9cf7ad1d84e68a7389ebe85c7a33db0506add6aabf7354eff9476e. Изменены9resources; Java/classes/libraries
и все остальные JAR entries побайтно прежние.
HTTP /login/readiness200, четыре static assets совпали с validated bytes.
Web ENV/mounts сохранены; остальные container IDs/images/running states прежние.
Flyway112 и fingerprint до/после совпали, JDBC pools/limits не менялись.
Worker/runner/боты/инфраструктура не обновлялись. Schema migration/backfill,
provider calls, secrets/flags/grants/config mutations не выполнялись.
Rollback: ui-350 image `sha256:822870b36afa9423143203cac64df046bf800fcc076b9b224b94a7960f61976b` и rollback.override.yml сохранены;
production rollback не выполнялся и не объявляется испытанным.

sandbox_green=true; source_applied=true; deployment=true; staged=false;
committed=false; pushed=false; db_migration=false; acceptance=false.

Evidence, source bundle, images/Compose guards и manual staging helper:
`C:\1C\backup\deploy-feedback-4ca73f33b-20261119\autoclose-5709623-r339-20261203\ui-352-20261208`. Собственный temporary worktree удаляется после сохранения evidence;
чужие storage worktrees и старые rollback images не затрагиваются.

## Рекомендации и ручная проверка

Сверены W3C APG accordion/tooltip и WCAG2.2 non-text contrast:
https://www.w3.org/WAI/ARIA/apg/patterns/accordion/
https://www.w3.org/WAI/ARIA/apg/patterns/tooltip/
https://www.w3.org/WAI/WCAG22/Understanding/non-text-contrast.html

Проверить Ctrl+F5, emoji/курсор, иконку/unread внутренней переписки, draft/files,
общий accordion, sidebar/rail, full-name tooltip и mobile. Ручная приёмка не
объявлена выполненной; прежние задачи не переводились в🟢 автоматически.

## Затронутые файлы

- `ai-context/rules/14-settings-modules-and-shared-styles.md`
- `ai-context/tasks/task-details/01-352.md`
- `ai-context/tasks/task-list.md`
- `docs/operator-guide.md`
- `docs/release-notes.md`
- `spring-panel/src/main/resources/scss/app/_neutral-ops-feedback.scss`
- `spring-panel/src/main/resources/scss/app/dialogs/_composer-ux.scss`
- `spring-panel/src/main/resources/scss/app/dialogs/_composer.scss`
- `spring-panel/src/main/resources/scss/app/dialogs/_workspace.scss`
- `spring-panel/src/main/resources/static/css/app.css`
- `spring-panel/src/main/resources/static/js/dialogs-details-runtime.js`
- `spring-panel/src/main/resources/static/js/dialogs-operator-collaboration.js`
- `spring-panel/src/main/resources/static/js/dialogs-templates-runtime.js`
- `spring-panel/src/main/resources/templates/dialogs/index.html`
- `tools/dialog-operator-collaboration-qa.cjs`
- `ai-context/changelog/2026-12-08_140617_dialog-composer-quiet-layout.md`
