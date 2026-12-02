# 01-333 — Снятие оставшихся лимитов размера вложений

Дата: 02.12.2026, Europe/Moscow. Baseline HEAD/origin/main:
`9e4a2ae657230eb035f4ce859de0971ef183d0bd`.

Пользовательский промт (дословно): «да, убирай. как и говорил ранее: нужно обрабатывать ограничения, возвращаемые либо api мессенджера, либо стороннего nginx».
Продолжение: «продолжи».

Сняты локальные byte caps анкеты (10 МиБ), внутренней переписки (50 МиБ),
GENERAL документов и legacy MAX входящего stream (256 МиБ). Новые произвольные
пределы не вводятся. Сохраняются число файлов, непустота, scope/current grants,
owner/revision/hash и запрет автоматического повтора SENDING/UNKNOWN.
Входящие анкеты и проверка скачивания обрабатываются потоково; MAX и проверенный
download используют временный файл с cleanup. GENERAL сохраняет durable BYTEA.

V110 снимает две DB проверки верхнего размера, сохраняет непустоту, добавляет
nullable delivery_error. Фактическая очищенная причина API/прокси при отправке
GENERAL файла сохраняется после reload; подтверждённая API отправка с ошибкой
сохранения не описывается как недоставка. Ответы стороннего API хранилища сохраняют
HTTP status и безопасную причину. URL/секреты/HTML не выводятся оператору.

Области: bot-core, Telegram/VK/MAX questionnaire download/writer/admission,
panel storage proof + read/ingestion, GENERAL document service/template,
internal attachment service/JS, V110, targeted tests, rule15/runbook/task333.

Валидация: 383 уникальных targeted Java теста панели (несколько прогонов,
последний результат каждого testcase GREEN), 572 теста ботов, 212 Node тестов.
Ошибок/пропусков нет. Полный Java suite проекта не запускался.
На настоящей изолированной PostgreSQL проверены вложения 51 МиБ internal и
11 МиБ GENERAL; core/proof — 61 МиБ. Реальным клиентам тесты ничего не отправляли.
Устаревшие ожидания fixture обновлены; Mockito spy ByteArrayInputStream на JDK25
заменён stream с настоящим delegate и прежними close assertions.

Сначала изменён detached sandbox, затем компактный patch проверен на втором
detached baseline; все 44 файла совпали с протестированным snapshot. Тот же
буквальный compact patch применён к main под HEAD/origin/content/clean-index
guards; final hashes совпали. Source applied=true, staged/committed/pushed=false.
Runtime на момент этой записи ещё не обновлён; миграция production не запускалась.
Образ собран и проверен: Java17, Bootstrap SRI, четыре JAR, image-only Compose.

Артефакты и RED/GREEN отчёты:
`C:/1C/backup/deploy-feedback-4ca73f33b-20261119/media-limits-9e4a2ae-r333-20261202`.
Старые образы/конфигурация и dump сохранены. Ручная приёмка пользователя ожидается.
