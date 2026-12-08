# Единые подсказки и изменение ширины списка диалогов

Время:2026-12-08T14:53:13.744863+03:00; задача01-353.

Промт пользователя:

ты писал: "Добавлены подсказка и градиент по четверти верхнего и нижнего края." добавь такой-же градиент и слева
подсказки в поле ввода почему-то имеют разную световую гамму. например "Внутренняя переписка..." светлый фон (кстати, при клике по ней, подсказка не пропадает), а остальные, например "Эмодзи" - на тёмном фоне. тестировал на светлой теме.
смау подсказку "Внутренняя переписка - клиент не видит" измени на " Внутренний чат"
Правую часть окна, где находится список активных диалогов, сделай масштабируемой в ширину, но не более чем в 2 раз от текущего размера

## Изменения

- У внутреннего чата симметричные primary borders и четыре градиента по25%
  верхнего/нижнего края: справа и слева.
- Подсказка входа «Внутренний чат»; unread остаётся на иконке и в accessible name.
- Кнопки client/internal composer и send-mode используют общий data-ui-tooltip,
  без дублирующих CSS/native/Bootstrap подсказок. Opt-in click scope скрывает
  tooltip после mouse/keyboard/touch активации, не меняя поведение иных компонентов.
- Правая rail имеет pointer resize по левой границе, role separator/ARIA,
  ArrowLeft/Right/Home/End и double-click reset. Максимум2× CSS default:
  220→440px,180→360px на меньшем desktop; сохраняется место для history.
  ResizeObserver учитывает окно/ширину sidebar; на stacked mobile ручка скрыта
  и колонка занимает всю ширину. Геометрия rail без transition для точного drag.
- SCSS/app.css и version keys изменённых ресурсов согласованы; обновлены
  operator guide/release notes, rule14 и browser QA.

## Проверки

14 MVC/Thymeleaf cases,3 Node cases GREEN. Actual HTML/production assets:
16 Edge/Chromium ×light/dark ×1600/1100/768/390, включая touch, hover/focus/click,
unread/private overlay,4gradient layers, pointer/keyboard bounds, reset и
смену breakpoint.4 прежних status tooltip/keyboard/touch cases GREEN.
32 shared style comparisons с pinned baseline GREEN, без отличий иных страниц.
Sass1.83, source syntax, git diff --check и docs101/1092 links GREEN.
QA работает только на loopback fixtures, без реальных сообщений/provider API.

Sandbox RED выявил влияние общей transition на flex-basis; для rail она снята.
Проверка background-size учитывает отдельный none/color layer. Hover проверяется
после завершения программного scroll. API/owner/scope/permission/send assertions
не ослаблялись; основной checkout меняется только после GREEN.

## Источник и runtime

Baseline/head/origin_main:c1f45e506d2e1a359010720df99fa850dc4e3b4b.
Source перенесён из detached worktree по exact file/hash guards; Git не staged.
Выпущена только panel-web, tag `iguana-panel:ui-353-c1f45e50-20261208`,
image `sha256:8b5f8243823070ed7de985b31a5fe0b5e57aad69397642c6839f4451c8a66968`, container `085a37b46fe13503a9f34ca33cc3c05368dbd70d2e5bba695c6a78d5d54f23ba`.
JAR SHA256:cd3972c8655dde8d623788b72a6b7666add7e46fbc975f862d26b5481b642df2. Изменены10resources; Java/classes/libraries
и все остальные JAR entries побайтно прежние.
HTTP /login/readiness200, шесть static assets совпали с validated bytes.
Web ENV/mounts сохранены; остальные container IDs/images/running states прежние.
Flyway112 и fingerprint до/после совпали, JDBC pools/limits не менялись.
Worker/runner/боты/инфраструктура не обновлялись. Schema migration/backfill,
provider calls, secrets/flags/grants/config mutations не выполнялись.
Rollback: ui-352 image `sha256:20005595f12a43322f94bb317366f87700b0681bbdee924e5ddba4029b854601` и rollback.override.yml сохранены;
production rollback не выполнялся и не объявляется испытанным.

sandbox_green=true; source_applied=true; deployment=true; staged=false;
committed=false; pushed=false; db_migration=false; acceptance=false.

Evidence, source bundle, images/Compose guards и manual staging helper:
`C:\1C\backup\deploy-feedback-4ca73f33b-20261119\autoclose-5709623-r339-20261203\ui-353-20261208`. Собственный temporary worktree удаляется после сохранения evidence;
чужие storage worktrees и старые rollback images не затрагиваются.

## Рекомендации и ручная проверка

Сверены W3C APG accordion/tooltip и WCAG2.2 non-text contrast:
https://www.w3.org/WAI/ARIA/apg/patterns/accordion/
https://www.w3.org/WAI/ARIA/apg/patterns/tooltip/
https://www.w3.org/WAI/WCAG22/Understanding/non-text-contrast.html

Проверить Ctrl+F5, симметричное выделение, название/цвет/скрытие подсказок,
перетаскивание левой границы списка диалогов, keyboard/reset и узкое окно.
Ручная приёмка не объявлена выполненной; прежние задачи не переводились в🟢.

Применимые правила: [operating protocol](../rules/00-agent-operating-protocol.md),
[guarded change](../rules/01-guarded-change-operator.md),
[production checkpoint](../rules/02-production-checkpoint-and-acceptance.md),
[владельцы общих стилей](../rules/14-settings-modules-and-shared-styles.md).

## Затронутые файлы

- `ai-context/rules/14-settings-modules-and-shared-styles.md`
- `ai-context/tasks/task-details/01-353.md`
- `ai-context/tasks/task-list.md`
- `docs/operator-guide.md`
- `docs/release-notes.md`
- `spring-panel/src/main/resources/scss/app/_neutral-ops-feedback.scss`
- `spring-panel/src/main/resources/scss/app/dialogs/_workspace.scss`
- `spring-panel/src/main/resources/static/css/app.css`
- `spring-panel/src/main/resources/static/js/dialogs-media-composer-enhancements.js`
- `spring-panel/src/main/resources/static/js/dialogs-operator-collaboration.js`
- `spring-panel/src/main/resources/static/js/dialogs-shell-runtime.js`
- `spring-panel/src/main/resources/static/js/dialogs.js`
- `spring-panel/src/main/resources/static/js/ellipsis-reveal.js`
- `spring-panel/src/main/resources/templates/dialogs/index.html`
- `spring-panel/src/main/resources/templates/fragments/ui-head.html`
- `tools/dialog-rail-controls-qa.cjs`
- `ai-context/changelog/2026-12-08_145313_dialog-tooltip-and-rail-width.md`
