# Разработка и проверка изменений

Проверено по исходникам 08.12.2026. Текущие модули требуют JDK 25; Maven
запускайте через wrapper из checkout. Runtime environment, рабочие файлы
и секреты не копируются в build fixtures. Для проверок документации нужен
Python 3.10+.

## Сборка

```powershell
.\spring-panel\mvnw.cmd -f .\spring-panel\pom.xml verify
.\java-bot\mvnw.cmd -f .\java-bot\pom.xml verify
```

Это проверки Maven-модулей, а не подтверждение live provider или всех browser
сценариев. Некоторым тестам нужен Docker/изолированный PostgreSQL. Отсутствие
инфраструктуры не заменять подключением к рабочей БД и не объявлять skip успехом.
Feedback acceptance включается отдельным профилем:
[README модуля](../java-bot/bot-feedback-acceptance/README.md).

Sass компилируется plugin в `spring-panel/pom.xml`. Исходники SCSS — source
of truth; generated CSS и версии/SRI в шаблонах должны соответствовать сборке.
JS entrypoints/facades, DOM hooks и порядок загрузки сохранять при рефакторинге.
Node regression tests находятся в `spring-panel/src/test/js`, browser helpers —
в `tools`; конкретные команды, Playwright/browser и fixture требования брать
из выбранного helper. Запускать релевантные изменениям проверки, не приписывать
локальному stub результат настоящего браузера или broker.

## Границы изменений

Backend — владелец бизнес-состояния и прав; child — transport adapter.
Flyway меняет схему, не ad-hoc startup DDL. SQL/CAS/locking допустимы там,
где обеспечивают целостность owner/scope и конкурентных действий.
Тексты ошибок показывают безопасную причину с этапом выполнения; неизвестная
доставка требует проверки, а не слепого повтора.

См. [структуру кода](SOURCE_LAYOUT_POLICY.md),
[модули](OOP_ARCHITECTURE_OVERVIEW.md), [транзакции](architecture/transaction-boundaries.md),
[настройки](architecture/settings-modules.md), [предпочтения UI](UI_PREFERENCES_OWNERSHIP.md).

## Обновление документации

Изменения API/ENV/ролей/прав сопровождать изменением соответствующего текущего
руководства. Source behavior, default и установленное состояние указывать
раздельно. Датированный audit/test report остаётся историей своего среза.
Не добавлять secrets, абсолютные пути чужой машины и ссылки на ignored target.

```powershell
python tools/update-environment-docs.py
python tools/check-project-docs.py
```

Каталог ENV генерируется только из tracked примеров/config/source и не читает
рабочий `.env`. Проверка охватывает локальные ссылки и anchors, текстовые
артефакты, code fences и соответствие каталога исходникам. Сетевые URL и
функциональность приложения ею не проверяются.

## Проверочный сценарий выпуска после архитектурного аудита

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File tools/release-readiness.ps1
```

Обычный запуск проверяет генерацию CSS, компиляцию и выполняет
[целевые регрессии](../tools/audit-regression-377.ps1): права и отзыв доступа,
автозакрытие, JDBC release, клиентские выборки/аналитику, SSE и outbox, Node-проверки
конкурентного применения фильтра и отдельный Nginx для границы телеметрии.
Нужны JDK 25, Node и Docker. PostgreSQL создаётся тестами; рабочая БД не используется.
JDBC release-тесты теперь также создают собственную БД по умолчанию. Явное подключение
к специальному native test cluster допускается только с проверкой его nonce.

`-SkipBuild` — промежуточная проверка исходников, без заявления готовности выпуска.
`-AllowDirty` разрешает проверять подготовленный diff, сохраняя проверку CSS до/после
генерации: сравниваются точные тексты с нормализацией переводов строк. Это позволяет
проверить воспроизводимость изменённого CSS до коммита, не ослабляя контроль содержимого.

[Browser helper](../tools/audit-377-browser-qa.cjs) использует HTML из
`ClientsControllerWebMvcTest` и актуальные assets. Настройте `PLAYWRIGHT_MODULE`,
`CHROMIUM_PATH`, `EDGE_PATH` для своей установки. Проверяются светлая/тёмная темы,
ширины 320/1440/3440, отмена старого поиска, сортировка, состояние загрузки и
аналитика независимо от страницы истории. Фикстуры API не доказывают доставку мессенджеру.

Замер десяти конкурентных SQL-читателей на 10 000 клиентах входит в тест выборки.
Он измеряет этот запрос в изолированной PostgreSQL, а не вместимость всей панели.
Перед выпуском дополнительно подтвердите точный image, отсутствие новых миграций,
сохранение env/mounts/pools, readiness и возможность rollback.
