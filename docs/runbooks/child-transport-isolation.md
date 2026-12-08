# Изоляция транспортных доступов child-ботов

Проверено по исходникам 08.12.2026. Нормальный путь подготовки новых каналов —
[автоматическая инфраструктура](automatic-bot-infrastructure.md). Ручная
процедура ниже нужна для контролируемого администрирования и старых сборок;
её не нужно повторять для уже подготовленного канала.

## Контракт

В RabbitMQ-режиме launcher передаёт отдельные API/SQL/Rabbit credentials
для canonical platform/channel. SQL и Rabbit login — `iguana_child_<channelId>`.
Ключи выводятся в разных HMAC domains; они не взаимозаменяемы. Master/signing
configuration должна проходить startup validation. Общие control-plane
credentials и broker management credentials в child не передаются.

Backend проверяет подпись, enabled principal, активный channel/platform и
точный owner/root до replay и ingestion. Служебная отправка дополнительно
проверяет текущий exact support_chat_id. SQL child имеет FORCE RLS только
на transport tables, без business tables/DDL/memberships/BYPASSRLS. V103
поднимает лимит управляемого SQL-login до 20; это не число диалогов.

AMQP содержит broker-validated user_id и независимую подпись bytes.
Configure запрещён, write только в inbound exchange, read только своей
outbound queue, без admin/impersonator tags. Startup проверяет реальные
права. Снятие доступа не разрешает повтор provider send и не мешает
сохранить положительную квитанцию уже принятой отправки.

Это изоляция transport API/SQL/Rabbit, а не полная OS/Redis/storage sandbox.
Операторские команды из групп отключены:
[panel-only-operator-actions.md](panel-only-operator-actions.md).

## Перед сменой контракта или credentials

Сохранить source/images, конфигурацию, DB backup и broker definitions.
Остановить intake/старых child штатно, разобрать outbox/ledger/receipts,
дождаться согласованного drain. Master, platform и signing secret нельзя
менять независимо от подписанных сохранённых событий и существующих roles.
Миграции выполняет db-migrate; затем совместимые backend и child artifacts.
Не выдавать общие/расширенные права для обхода startup failure.

В selected-media транзакциях channel читается FOR SHARE, root — FOR UPDATE.
Не повышать общий channel lock до UPDATE: параллельные ingress будут
взаимно блокироваться. Проверить replay/rebind/revoke и JDBC release на
изолированной PostgreSQL, затем отдельно provider smoke.

## Подготовка файлов для каждого канала

На Windows машине с рабочим checkout, **после выбора реального channel ID**:

```powershell
# Пример: замените 22/max на значения из панели.
powershell.exe -NoProfile -File .\scripts\prepare-child-transport.ps1 -ChannelId 22 -Platform max
```

Скрипт запросит точные настроенные `APP_INTERNAL_BOT_API_TOKEN` и
`APP_INTERNAL_BOT_API_SIGNATURE_SECRET` через SecureString. Пустой второй ввод
означает пустой signing secret в конфигурации. Не передавать secrets строками
в command line, transcript или чат. При нестандартном broker vhost/exchanges
задать параметры `VirtualHost`, `InboundExchange`, `OutboundExchange`,
`OutboundDeadLetterExchange` согласно конфигурации.

Результат — новый каталог в `.tmp` с ACL только текущего Windows SID:

- `provision.sql` содержит производный SQL password;
- `rabbitmq-definitions.json` содержит salted password hash и точные очереди/
  bindings/permissions одного child;
- `manifest.json` содержит hashes/identity и `Applied=false`, без secrets.

Скрипт не подключается к БД/брокеру и не читает конфигурацию приложения.
Готовые файлы секретны; не добавлять их в Git, не печатать SQL/definitions в
логи. Salted hash использует [официальный формат RabbitMQ](https://www.rabbitmq.com/docs/passwords).

## Применение администратором

В той же runtime-сессии сначала получить полные ID контейнеров именно выбранного
Compose проекта. Подставить их и реальные DB/user в переменные ниже; проверить
image и project labels. Здесь нельзя использовать ID из старого checkpoint.

```powershell
$pgContainer = '<полный ID PostgreSQL выбранного проекта>'
$rabbitContainer = '<полный ID RabbitMQ выбранного проекта>'
$database = '<реальное имя БД>'
$databaseAdmin = '<администратор БД с правом CREATE ROLE и GRANT>'
$privateDirectory = '<полный путь каталога из manifest.json>'
docker inspect --format '{{.Id}} {{.Config.Image}} {{index .Config.Labels "com.docker.compose.project"}}' $pgContainer $rabbitContainer
```

После сверки ID, backup и V86 выполнить однократный provision:

```powershell
Get-Content -LiteralPath (Join-Path $privateDirectory 'provision.sql') -Raw |
    docker exec -i $pgContainer psql -X -v ON_ERROR_STOP=1 -U $databaseAdmin -d $database
if ($LASTEXITCODE -ne 0) { throw 'SQL provisioning failed; children must remain stopped' }
```

SQL выполняется одной транзакцией, требует exact active canonical channel и
отказывается присваивать/ротировать существующую роль. PUBLIC grants требуют
отдельного разбора, скрипт не отзывает их глобально. Не применять повторно после
ошибки без проверки роли/привязки. Не использовать `psql -a/-e` или statement
logging для файла с credentials.

В старых сборках без автоматической подготовки provision нужен до первого запуска. Удаление
канала удаляет его binding в V86, закрывая API/новые SQL действия; SQL/Rabbit
login автоматически не удаляется. Отзыв оставшихся подключений и удаление
неиспользуемых identities выполняет администратор после разбора receipts/drain.

Для RabbitMQ definitions уже должны существовать backend-owned exchanges.
После проверки выбранного контейнера импортировать один файл:

```powershell
$definitionPath = '/tmp/iguana-child-' + [guid]::NewGuid().ToString('N') + '.json'
docker cp (Join-Path $privateDirectory 'rabbitmq-definitions.json') "${rabbitContainer}:$definitionPath"
if ($LASTEXITCODE -ne 0) { throw 'Definitions copy failed' }
docker exec $rabbitContainer rabbitmqctl import_definitions $definitionPath
if ($LASTEXITCODE -ne 0) { throw 'Definitions import failed; inspect broker state before retry' }
docker exec $rabbitContainer rm -- $definitionPath
if ($LASTEXITCODE -ne 0) { throw 'Remove the private temporary definitions file in the selected container' }
```

Импорт брокера не является общей транзакцией с SQL. Проверить login без tags,
configure=`^$`, write только inbound exchange и read только own outbound queue,
две очереди и bindings. Children не объявляют ресурсы сами. Не расширять права
до `.*`, не возвращать общие credentials при startup failure.

Запустить новые bot jars через обновлённый bot-runner, сначала один тестовый
канал. Проверить startup principal gate, обычный intake/ответ, историю только
данного канала и отказ при чужом channel/root/service-chat. Затем остальные
каналы и controlled revoke/rebind/restart. Зафиксировать фактические revisions,
версию схемы, результаты и flags в отчёте проверки. Файлы с credentials хранить
с закрытыми ACL согласно принятой политике, отдельно от test evidence.

## Приёмка и rollback

Изолированные проверки выполняются на текущем source с JDK 25 и отдельным
Docker/SQL fixture. Команда и ограничения runner:
[MAX media](max-linked-questionnaire-media.md). Не смешивать прежние counts
R291/R292/R299 с текущей матрицей R301; итог берётся из свежего отчёта.
Проверять API/SQL/AMQP principals, replay и параллельный ingress отдельно
от live provider доставки.

При неуспехе остановить новый intake/детей, сохранить outbox/ledger/receipts,
вернуть совместимые backend/launcher/bot images по сохранённому плану.
Не удалять schema/principals/receipts и не выдавать старым детям общий доступ.
Ротация и восстановление старых in-flight envelopes требуют отдельного
плана. Неопределённый исход не разрешает повторную отправку.
