# Владельцы модулей настроек и общих стилей

Размер файла — повод проверить обязанности, а не основание для механического дробления.

- `auth-management.js` владеет состоянием, загрузкой, capabilities, событиями и
  внешними точками входа. Фото, профиль/пароль, роли и оргструктура используют
  отдельные `auth-management-{photo,user,roles,organization}.js` с явным host context.
  Не копировать mutable state и не подменять экземпляр через prototype mixins.
  Сохранять identity связанных обработчиков и вызываемые host hooks.
- `bot-settings.js` владеет lifecycle страницы и каноническим состоянием.
  Model, rating и question editor читают его через live getters/setters.
  Не читать контекст в момент создания фабрики: часть значений инициализируется позже.
  Не возвращать перекрывающие объявления функций. Шаблон загружает зависимости
  перед host; fixture/CDP tools должны загружать тот же набор.
- `RmsLicenseMonitoringService` владеет очередью, lifecycle, транзакциями и DTO/API.
  `RmsLicenseClient`, `RmsTextCodec`, `RmsNetworkProbe` — внутренние компоненты
  протокола/текста/команд. Не переносить в них repositories и scheduling.
- Общие правила страниц: `app/_ui-foundation.scss`. Кнопка закрытия:
  `style/_close-button.scss`. Уведомления, controls, resize — отдельные style partials.
  Не добавлять ещё один глобальный override ради локального исключения.
  Сохранять порядок Sass emission; исходник SCSS и собранный CSS изменять вместе.
- Представление статуса диалога принадлежит `DialogsPresentationRuntime`: одна
  семантика иконок для списка и карточки, текст/ARIA и исходные dataset сохраняются.
  Общие подсказки принадлежат `ellipsis-reveal.js`, без таймеров на каждую строку.
  Root overlays задают шрифт в своём компоненте: они могут находиться вне `<body>`.
- Исторические recovery snapshots не возвращать в Git. Проверка/восстановление:
  `docs/architecture/recovery-archive.md`. Рабочие БД не являются архивными артефактами.
- Шаблоны действий диалога используют общий native `details.ui-disclosure-native`,
  без hover/focus таймеров. Вход во внутреннюю переписку — кнопка с tooltip и unread
  у composer; раскрытие не прокручивает основную страницу. Icon-only подписи
  остаются доступны с клавиатуры/экранному диктору, EmployeeProfiles сохраняет ФИО.
- Composer использует только общий `data-ui-tooltip`; `title`/CSS `data-tooltip`
  не дублируют подсказку. Action-scope `data-ui-tooltip-dismiss-on-click` скрывает
  её после активации, не меняя hover/focus/touch contract остальных компонентов.
  Rail resize принадлежит DialogsShellRuntime; максимум2× CSS default, с clamp
  при смене viewport и без горизонтального resize в stacked mobile layout.

При изменении этих границ: Node composition tests, соответствующие browser QA,
targeted Java tests и сравнение ресурсов готового JAR. Для общих стилей использовать
`tools/shared-ui-style-qa.cjs` с pinned `UI_BASELINE_REF`; разрешать только явно
обоснованные изменения вычисленных стилей.

- Shell domain bootstrap/deep-link ждёт события `settings:runtime-ready` от PageInitRuntime;
  фабрики и callbacks должны существовать до init. Не заменять готовность таймером.
- Настройками отчёта владеет reporting-manager-bindings, выборкой/CSV/status —
  report-register с live getter. Owner/revision задаёт сервер; legacy enabled не запускает очередь.

- Повторяемые административные действия edit/save/cancel/add — native button
  с системной иконкой, доступным именем и общим tooltip; disabled/busy сохраняют
  геометрию. Осмысленные основные действия могут сохранять текст.
- Новая/изменяемая разметка проверяется по W3C WAI: names/labels, keyboard/focus,
  tooltip Escape и reflow320px. Это не заявление о сертификации всего проекта.
  https://www.w3.org/WAI/ARIA/apg/patterns/button/
  https://www.w3.org/WAI/tutorials/forms/labels/
  https://www.w3.org/WAI/WCAG22/Understanding/reflow.html
- BusinessBadgeRuntime — единый stateless владелец list/header business semantics;
  настройки не стираются hover style. Не расширять dialogs host копией renderer.

- Иконка звука отражает сохранённый выбор пользователя, а не состояние AudioContext.
  Разблокировка браузером не включает выключенный звук. Выключение останавливает
  активные сигналы, storage-событие синхронизирует вкладки; сетевых запросов нет.
- Общий preview диалога принимает selector хоста, сохраняет URL/карточку и modifier
  clicks. При добавлении хоста обновлять allowlist DialogEmbeddedRuntime; остаются
  same-origin, frame/source и owner-проверки. Список внутри iframe скрыт до показа.
- В заметке служебные ссылки остаются в сериализуемом body, но редактор разделяет
  текст и вложения. Dirty baseline сбрасывается только после подтверждения записи;
  закрытие встроенной формы проверяет её состояние, ошибка сохраняет черновик.
