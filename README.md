# Iguana

![Логотип Iguana](spring-panel/src/main/resources/static/iguana-icon.svg)

Iguana - многоканальная support CRM и операторская панель для обработки обращений из `Telegram`, `VK` и `MAX`.
Проект объединяет приём сообщений, очередь диалогов, карточки клиентов, базу знаний, аналитику, управление ботами и служебные сценарии сопровождения в одном контуре.

Этот репозиторий ориентирован в первую очередь на Windows-эксплуатацию, но содержит и Linux-скрипты запуска. Основной UI и orchestration живут в `spring-panel`, а транспортные боты и shared runtime - в `java-bot`.

## Актуальная документация

Статус задачи01-278, выполненная MAX PG/Rabbit приёмка R301 и оставшиеся блоки:
[карточка задачи](ai-context/tasks/task-details/01-278.md).

R322: Telegram1 предлагает только «1. Суши» / «2. Блины», выбор кнопкой или
номером. «Без бизнеса», QA бизнес и технические ID/коды убраны из этого меню.
Подключены рабочие копии стандартного вопросника и199 активных локаций.
Исправлены /start и /cancel после регистрации обращения/потери подтверждения.
155 bot tests/3 suites GREEN; обновлён только Telegram artifact в bot-runner
(image33810b091477). Текущий Compose/rollback и границы приёмки — Runtime R322
в карточке задачи. MAX2/Telegram3 GENERAL и выбранный mirror profile сохранены.
QA AI правило отозвано; прежний trigger больше не является текущим шагом.
Пять общих S6 gates остаются открытыми.

Рабочий backend R318 из committed63f1fb416: imagea7518faf8c41.
Установлены исправление гонки inbox R317 и отдельная критичность категорий
P1–P5 с настройкой шаблонов и диаграммами дашборда.
AI UI включён; в R316 один Telegram автоответ подтверждён получателем, replay/restart
worker не создал дубля. QA rules отозваны, тестовые обращения завершены/AI заблокирован.
342 targeted Java tests/9 suites и18 рабочих browser checks R318 — GREEN.
В R319 включён intake BUSINESS/GENERAL: Telegram1 предлагает QA бизнес и
«Без бизнеса»; MAX2 и Telegram3 направляют новые обращения «Без бизнеса».
Исправлен отказ /start: клиент определения канала передаёт ID из launcher identity,
не ослабляя серверную изоляцию. 690 bot tests/16 suites GREEN; три bot JAR
пересобраны, обновлён только bot-runner (imagedaafdaadb69e, baseline7493c908e
+непроиндексированное исправление). Backend R318 и схема V91 сохранены.
Полная provider-приёмка ещё открыта; текущие настройки/rollback — Runtime R319
в карточке задачи.
В R320 настоящий Telegram BUSINESS root и вложение прошли scoped просмотр/
скачивание154 bytes/SHA256 и точный replay без дублей. Канал1 переведён с
нестабильного mirror на официальный Telegram API; отдельный DIRECT ответ ID10469
подтверждён получателем. QA exact AI правило подготовлено, входящий триггер ещё
ожидается. Код R319 уже committed568df16a2 и совпадает с установленным payload;
новая пересборка не требовалась. Остальные S6 ветки остаются открытыми.
R321 восстановил запуск Telegram1 после выбора сохранённого mirror profile:
удалён конфликтующий explicit base_url, профиль сохранён. Реальные getMe/polling
прошли, теперь процесс использует выбранное зеркало без CONNECT. Проверка профиля
в панели подтверждает только TCP доступность; подробности — Runtime R321 карточки.
Общие инциденты и доставка проверены через реальные сессии.
Текущие Compose/rollback, границы хранения и оставшаяся приёмка:
[AI boundaries](docs/runbooks/ai-data-boundaries.md).
Общие задачи, проекты и Kanban активированы с R305:
отдельные права и участники, полный доступ системного ROLE_ADMIN, журнал
изменений и проверка допуска при доставке уведомлений/SSE. Сквозная проверка
через реальные сессии пройдена; текущая схема БД V91. Правила и остаток общей задачи:
[контракт доступа и оставшиеся работы](docs/runbooks/shared-work-access.md).

Если нужен один главный документ по текущему состоянию проекта на `1 сентября 2026 года`, начинайте с [docs/CURRENT_PROJECT_DOCUMENTATION.md](docs/CURRENT_PROJECT_DOCUMENTATION.md).

Если нужен именно production launch runbook с checklist, cutover, smoke и rollback, используйте [docs/runbooks/production-launch-checklist.md](docs/runbooks/production-launch-checklist.md).

Для детального интеграционного контракта по webhook ingress, internal bot API, request signing, idempotency, retries, DLQ и replay используйте [docs/integration-contract-hardening.md](docs/integration-contract-hardening.md).

Для отдельного rehearsal миграции, сверки данных и пошагового production smoke используйте [docs/runbooks/postgresql-cutover-rehearsal.md](docs/runbooks/postgresql-cutover-rehearsal.md) и [docs/runbooks/production-e2e-smoke.md](docs/runbooks/production-e2e-smoke.md).

Для roadmap мониторинга support-систем, внешних SaaS/API и корпоративных зависимостей используйте [docs/support-systems-monitoring-roadmap.md](docs/support-systems-monitoring-roadmap.md).

Для containerized contour с `spring-panel + PostgreSQL + RabbitMQ + Redis + MinIO + bot-runner` используйте [docs/docker-production-contour.md](docs/docker-production-contour.md), [docker-compose.production-contour.yml](docker-compose.production-contour.yml) и для публичного ingress [docs/runbooks/docker-production-edge-deploy.md](docs/runbooks/docker-production-edge-deploy.md) вместе с [docker-compose.production-edge.yml](docker-compose.production-edge.yml).

В production `bot-runner` запускается в единственном экземпляре и автоматически поднимает отдельный runtime для каждого активного канала из PostgreSQL. Canonical `docker-compose.production-contour.yml` больше не содержит static `bot-telegram` / `bot-vk` / `bot-max`. Аварийные compatibility runtime вынесены в `docker-compose.production-legacy-bots.yml` и запускаются только через guarded `scripts/docker-production-legacy-bots.ps1/.sh`, которые блокируют start, пока работает `bot-runner`.

В нём собраны:

- актуальная архитектура `spring-panel` и `java-bot`;
- текущие правила UI и client-side runtime;
- ownership данных, storage и infrastructure contour;
- карта модулей, потоков данных и практические правила развития проекта.

## Что есть в системе

- операторская панель с очередью обращений, историей сообщений, назначением ответственных и SLA;
- каналы `Telegram`, `VK`, `MAX` с отдельными runtime-процессами ботов;
- шаблоны вопросов, сценарии оценок, авто-действия и аналитические разрезы по обращениям;
- карточки клиентов, канальные идентификаторы, вложения и история обращений;
- база знаний и сопутствующий knowledge workflow;
- dashboard и operational analytics по каналам, бизнесам, локациям, сотрудникам и продуктовым направлениям;
- контур мониторинга и служебные настройки проекта;
- shared JSON-справочники в `config/shared/`.

## Архитектурная схема

### `spring-panel/`

Spring Boot приложение с серверным UI и backend-логикой:

- страница диалогов;
- dashboard;
- настройки каналов, ботов, шаблонов, ролей и оргструктуры;
- база знаний;
- управление запуском bot runtime;
- серверные API для operator workflow и внутренних runtime-сценариев.

### `java-bot/`

Maven multi-module проект с ботами и общим ядром:

- `bot-core` - общая бизнес-логика, runtime-сервисы, question flow, ticket lifecycle;
- `bot-telegram` - Telegram runtime;
- `bot-vk` - VK runtime;
- `bot-max` - MAX runtime.

### `config/shared/`

Общие JSON-конфиги, которые используются приложением и ботами:

- `settings.json` - прикладные настройки и справочники;
- `locations.json` - локации и связанные данные;
- `org_structure.json` - оргструктура и отделы;
- `monitoring-credentials.key` - служебный ключ для monitoring-контура.

## Быстрый старт

### Windows

1. Установите `JDK 25`.
2. Перейдите в каталог `spring-panel`.
3. Запустите `.\run-windows.bat`.
4. Дождитесь старта Spring Boot.
5. Откройте панель по адресу `http://localhost:8080/`.

Базовый сценарий:

```powershell
cd spring-panel
.\run-windows.bat
```

На свежем клоне `run-windows.bat` теперь сам запускает first-run bootstrap:

- создаёт корневой `.env`, если его ещё нет;
- подготавливает `attachments/`, `logs/` и `bot_databases/`;
- поднимает локальные `PostgreSQL` и `RabbitMQ`, переводит старт в `APP_DB_MODE=postgresql` и включает `APP_INTEGRATION_TRANSPORT_MODE=rabbitmq`;
- если Docker/обязательная PostgreSQL infrastructure недоступны, bootstrap завершается ошибкой;
- дефолтные runtime-конфиги `spring-panel` и `java-bot` используют `APP_DB_MODE=postgresql`;
- любой альтернативный SQL DB mode для panel/bot runtime отклоняется fail-closed.

Если нужен именно dockerized contour, а не local process bootstrap, используйте:

```powershell
docker compose -f docker-compose.production-contour.yml up -d --build
```

Для contour с публичным ingress через `nginx` поверх того же стека:

```powershell
docker compose -f docker-compose.production-contour.yml -f docker-compose.production-edge.yml up -d --build
```

Или штатные helper-скрипты:

```powershell
.\scripts\docker-production-up.ps1 -Build
.\scripts\docker-production-up.ps1 -Build -Edge
.\scripts\docker-production-up.ps1 -ValidateOnly
```

После успешного detached-запуска с пересборкой helper scripts не чаще раза в
неделю очищают старые образы проекта без тегов. Ручной отчёт:

~~~powershell
.\scripts\docker-maintenance.ps1
~~~

Подробности и настройки: [обслуживание Docker-хранилища](docs/docker-production-contour.md#обслуживание-docker-хранилища).

После старта проверьте, что `bot-runner` healthy и только он владеет запуском активных каналов:

```powershell
docker compose -f docker-compose.production-contour.yml ps
docker compose -f docker-compose.production-contour.yml logs --tail 200 bot-runner
```

Для ручного повторного bootstrap используйте `scripts/bootstrap-first-run.ps1` или `scripts/bootstrap-first-run.sh`.

Если порт `8080` занят, `run-windows.bat` пытается подобрать свободный HTTP-порт автоматически.

Пример запуска с параметрами:

```powershell
$env:JAVA_OPTS='-Xmx1024m'
$env:SPRING_OPTS='--server.port=8080'
.\run-windows.bat
```

### Linux

```bash
cd spring-panel
export JAVA_OPTS="-Xmx1024m"
export SPRING_OPTS="--server.port=8080"
./run-linux.sh
```

## Что нужно для рабочего запуска

Минимальный набор:

1. `JDK 25`.
2. Исходники этого репозитория.
3. Docker Desktop для локального PostgreSQL-first bootstrap либо доступные PostgreSQL, RabbitMQ, Redis и S3-совместимое object storage для внешнего окружения.
4. Корректные токены/секреты окружения для нужных каналов.
5. JSON-конфиги в `config/shared/`.
6. Постоянный защищённый источник production-секретов; значения из `.env.example` использовать в production нельзя.

Maven wrapper уже лежит в репозитории, поэтому отдельная установка Maven обычно не требуется.

## Каталоги, которые важно знать

| Каталог | Назначение |
| --- | --- |
| `spring-panel/` | UI, backend, настройки, dashboard, knowledge base, orchestration |
| `java-bot/` | код и runtime модулей ботов |
| `config/shared/` | shared JSON-конфиги |
| `attachments/` | пользовательские вложения, knowledge assets, аватары и другие файлы |
| `bot_databases/` | исторические per-channel DB artifacts; не являются runtime datasource или поддерживаемым import input |
| `docs/` | эксплуатационная и архитектурная документация |
| `ai-context/` | AI-контекст, правила проекта, task-tracking и changelog |

## Данные и хранилища

Production source of truth - PostgreSQL. В нём находятся business data панели, операторы, диалоги, сообщения, настройки каналов и runtime-ownership. RabbitMQ обеспечивает transport boundary, Redis - coordination и leases, а MinIO/S3 - медиа и файлы.

PostgreSQL — единственная SQL/реляционная БД проекта. Исторические DB artifacts не являются runtime/input contract. Актуальные runtime boundaries описаны в [docs/database_distribution.md](docs/database_distribution.md) и [docs/BOT_RUNTIME_CONTRACT.md](docs/BOT_RUNTIME_CONTRACT.md).

## Конфигурация

Проект использует:

- переменные окружения;
- PostgreSQL как production database;
- JSON-настройки в `config/shared/`;
- UI-настройки через `spring-panel`.

Ключевые переменные normal runtime:

- `APP_DB_MODE=postgresql`
- `SPRING_DATASOURCE_URL`
- `SPRING_DATASOURCE_USERNAME`
- `SPRING_DATASOURCE_PASSWORD`
- `APP_INTEGRATION_TRANSPORT_MODE`
- `APP_COORDINATION_MODE`
- `APP_STORAGE_OBJECT_MODE`
- `APP_STORAGE_ATTACHMENTS`
- `TELEGRAM_BOT_TOKEN`
- `VK_BOT_TOKEN`
- `MAX_BOT_TOKEN`

Legacy `APP_DB_*` path keys и `APP_BOT_DATABASE_DIR` сохраняются только как archive/import/diagnostic source hints и не являются live datasource contract.

Полный список смотрите в [docs/environment_variables.md](docs/environment_variables.md).

## Как обычно запускается Iguana

1. `db-migrate` применяет миграции и завершает работу.
2. Поднимаются `ops-worker`, `panel-web` и `bot-runner`.
3. `bot-runner` читает активные каналы и запускает по одному дочернему процессу на канал.
4. Операторы работают с обращениями через страницу диалогов.

Панель остаётся центром конфигурации и operational control. При создании или активации канала supervisor подхватывает его без добавления нового Compose service; для изменения конфигурации конкретного канала используйте UI, а не дублирующий статический bot container.

## Главные документы

### Старт и эксплуатация

- [docs/IGUANA_PROJECT_GUIDE.md](docs/IGUANA_PROJECT_GUIDE.md)
- [docs/runbooks/production-launch-checklist.md](docs/runbooks/production-launch-checklist.md)
- [docs/runbooks/postgresql-cutover-rehearsal.md](docs/runbooks/postgresql-cutover-rehearsal.md)
- [docs/runbooks/production-e2e-smoke.md](docs/runbooks/production-e2e-smoke.md)
- [docs/observability-baseline.md](docs/observability-baseline.md)
- [docs/docker-production-contour.md](docs/docker-production-contour.md)
- [docs/runbooks/docker-production-edge-deploy.md](docs/runbooks/docker-production-edge-deploy.md)
- [docs/support-systems-monitoring-roadmap.md](docs/support-systems-monitoring-roadmap.md)
- [docs/integration-contract-hardening.md](docs/integration-contract-hardening.md)
- [docs/IGUANA_DATA_LIFECYCLE_AND_STORAGE_STRATEGY.md](docs/IGUANA_DATA_LIFECYCLE_AND_STORAGE_STRATEGY.md)
- [docs/IGUANA_TRANSFER_WINDOWS.md](docs/IGUANA_TRANSFER_WINDOWS.md)
- [docs/windows_setup.md](docs/windows_setup.md)
- [docs/configuration.md](docs/configuration.md)
- [docs/environment_variables.md](docs/environment_variables.md)
- [docs/database-paths.md](docs/database-paths.md)
- [docs/database_distribution.md](docs/database_distribution.md)

Для быстрой инвентаризации storage/growth используйте `python scripts/report-iguana-storage.py` или откройте в админке `Настройки -> Storage inventory Iguana`.

### Боты и каналы

- [docs/java_bot.md](docs/java_bot.md)
- [docs/vk_bot_setup.md](docs/vk_bot_setup.md)
- [docs/max_bot_setup.md](docs/max_bot_setup.md)
- [docs/BOT_RUNTIME_CONTRACT.md](docs/BOT_RUNTIME_CONTRACT.md)
- [docs/conversation_flow.md](docs/conversation_flow.md)

### Архитектура и развитие

- [docs/CURRENT_PROJECT_DOCUMENTATION.md](docs/CURRENT_PROJECT_DOCUMENTATION.md)
- [docs/OOP_ARCHITECTURE_OVERVIEW.md](docs/OOP_ARCHITECTURE_OVERVIEW.md)
- [docs/ARCHITECTURE_AUDIT_2026-04-08.md](docs/ARCHITECTURE_AUDIT_2026-04-08.md)
- [docs/ARCH_UI_REFACTORING_ROADMAP_2026-04-15.md](docs/ARCH_UI_REFACTORING_ROADMAP_2026-04-15.md)
- [docs/REFACTORING_PLAN_2026.md](docs/REFACTORING_PLAN_2026.md)
- [docs/POSTGRESQL_FIRST_READINESS_CLOSEOUT.md](docs/POSTGRESQL_FIRST_READINESS_CLOSEOUT.md)

## Перенос на другую машину

Для переноса и запуска на другом Windows-хосте используйте:

- [docs/IGUANA_TRANSFER_WINDOWS.md](docs/IGUANA_TRANSFER_WINDOWS.md) - полная инструкция;
- [scripts/export-iguana-portable.ps1](scripts/export-iguana-portable.ps1) - воспроизводимая сборка переносимого пакета.

По умолчанию экспорт формируется в `C:\Intel\iguana`.

## Если нужно быстро разобраться в проекте

Рекомендуемый порядок чтения:

1. `README.md`
2. [docs/IGUANA_PROJECT_GUIDE.md](docs/IGUANA_PROJECT_GUIDE.md)
3. [docs/IGUANA_TRANSFER_WINDOWS.md](docs/IGUANA_TRANSFER_WINDOWS.md)
4. [docs/environment_variables.md](docs/environment_variables.md)
5. [docs/database-paths.md](docs/database-paths.md)
6. [docs/java_bot.md](docs/java_bot.md)

## Практический смысл этого репозитория

Iguana - не просто кодовая база, а рабочий support-контур с PostgreSQL-данными, ботами, объектным хранилищем, вложениями и служебными настройками. Поэтому для корректного переноса важно относиться к репозиторию как к приложению вместе с данными и persistent infrastructure, а не только как к исходникам.

Existing installations: [Java 25 / Spring Boot 4.2 upgrade and rollback](docs/java25-upgrade.md). Preserve local configuration before pulling the change that removes it from Git.
