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

Тестовые Spring-контексты панели получают отдельные схемы PostgreSQL, чтобы
учётные записи и курсоры одной группы проверок не влияли на другую. При
сравнении миграций проверять сохранность всех исходных столбцов и отдельно
проверять поля, добавленные следующими версиями схемы.

В тестовой JVM панели ранний JUnit listener направляет внешние маршруты JDK
HTTP-клиентов через собственный локальный proxy: он возвращает 502 и ничего
не пересылает. Loopback остаётся доступным для обработчиков теста. Явные сетевые
профили тестов также должны указывать на локальные fixtures. Рабочие реквизиты
и live provider для этих проверок не нужны. Длинный classpath дочерних тестовых
JVM на Windows передавать через Java argument file (`@file`).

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

Обычный запуск выполняет полный `clean verify` панели и ботов, Node/browser/
Nginx-проверки, изолированную смешанную нагрузку и вторую холодную компиляцию.
Комплект сохраняется только после совпадения JAR и успешных проверок.
Подготовка инструментов, manifest и границы доказательства описаны в
[процедуре проверенного выпуска](runbooks/verified-release.md).
`-SkipBuild` оставляет промежуточную проверку исходников без release acceptance.
