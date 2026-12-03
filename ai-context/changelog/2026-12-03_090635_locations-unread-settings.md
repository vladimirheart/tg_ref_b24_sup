# 01-338 — Локации, непрочитанные и первое открытие настроек

Время: 03.12.2026, 09:06 МСК. Статус: 🟣 ожидается ручная приёмка.

Пользовательский промт (дословно):

> тянутся дубли локаций. это какой-то баг или есть ошибки в iikochain, хотя я их не нашёл
> и ещё: на странице диалогов есть счётчик непрочитанных внутренних сообщений: он то появляется, то исчезает.
> дополнительно: при открытии страницы настроек, она перемаргивает один раз, как будто второй раз загружается

Приложен скриншот списка вариантов локации в боте. Ранее пользователь уточнил:
живой проект находится на другой машине.

Затронуты BotRuntimeConfigService, SettingsCatalogService,
dialogs-operator-collaboration.js, settings-permissions.js, templates dialogs/index
и settings/index; targeted Java/Node tests и tools/ui-runtime-stability-qa.cjs;
task-list и task-details/01-338. Два старых PostgreSQL harness обновляют constructor.

Runtime перестал терять statuses при выдаче дерева ботам: закрытые записи и
ветки отфильтровываются тем же policy, что в редакторе пресетов, до canonical
business-label remapping. В локальном JSON видны закрытые старые написания из
скриншота. Проверка live iiko не выполнялась; исходные данные/история/identity
сохранены, fuzzy объединения похожих активных названий нет.

Unread больше не пропадает при временном сбое API или замене строк списка.
Есть full-owner cache guards и защита от stale responses/read acknowledgement;
подтверждённая потеря доступа/ноль очищают badge. Settings использует snapshot
прав из серверного HTML сразу, без фазы скрытия всех карточек; refresh объединён,
подтверждённые revocations применяются. Backend permissions не менялись.

Проверки: Node275, Java123, actual-page browser2 группы (light/dark, включая
короткое окно), page errors0; JAR exact resource/class/CSS byte checks. Это
targeted Java suite. RED fixture/harness logs сохранены и объяснены в task detail.
Изменения проходят pinned sandbox → guarded exact-byte перенос; фактическое
применение отражает target/ui-338-apply.json. Commit/push/deploy, работа с live
DB, миграции, backfill, внешние API и отправка сообщений не выполнялись.
