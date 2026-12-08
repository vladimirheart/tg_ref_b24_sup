# Контракт интеграций и ошибок доставки

Проверено по исходникам 08.12.2026. Базовый контракт:
[BOT_RUNTIME_CONTRACT.md](BOT_RUNTIME_CONTRACT.md).

## Публичный и внутренний вход

MAX webhook завершается на `spring-panel`, который проверяет канал/секрет
и направляет запрос внутреннему runtime. MAX обычно работает polling; webhook —
явно выбранный режим. VK в штатном supervisor-контуре использует long-poll;
edge compatibility route на static bot-vk требует отдельной topology и не
является backend relay к динамическому child. Child-порты не публикуются
напрямую. Повтор проходит dedup и проверку актуального owner/scope.

`/internal/api/bot/**` требует `X-Iguana-Bot-Api-Token`.
Control-plane использует `APP_INTERNAL_BOT_API_TOKEN`; в штатном RabbitMQ
контуре child получает производный platform/channel token вместо общего.
Подлинность child не даёт прав оператора или доступа к чужому root.

## Подпись запроса

Заголовки: `X-Iguana-Request-Timestamp`, `X-Iguana-Request-Signature`.
HMAC-SHA256 вычисляется над точными bytes:

```text
METHOD + "\n" + PATH_WITH_QUERY + "\n" + TIMESTAMP + "\n" + SHA256(BODY_BYTES)
```

Для child подпись обязательна и использует его API token. Для control-plane
используется настроенный signature secret, иначе общий API token; требование
подписи задаётся `APP_INTERNAL_BOT_API_REQUIRE_REQUEST_SIGNATURE`.
Default допустимого смещения времени — 5 минут. URL/query, регистр method
и bytes тела должны соответствовать request guard; повторная сериализация
JSON после подписания меняет digest.

Источник: [InternalBotApiRequestGuardService.java](../spring-panel/src/main/java/com/example/panel/security/InternalBotApiRequestGuardService.java).
Секреты не помещать в URL, логи, screenshots или command line. Смена master
не является безобидным restart: она затрагивает child credentials и очередь
подписанных событий.

## Повтор и идемпотентность

Write API поддерживает `X-Iguana-Idempotency-Key`. Ключ связан с запросом и
principal; завершённый успешный ответ можно воспроизвести, параллельный
in-flight запрос даёт конфликт. До replay повторяются проверки текущего
доступа. Production coordination — Redis, локальная cache нужна только
для соответствующего нерабочего режима.

AMQP использует durable inbox/outbox, точную delivery identity, подпись
исходных bytes и broker-validated `user_id`. Child может публиковать только
в inbound exchange и читать свою outbound queue. SQL receipt защищён RLS.
Сохранение положительной квитанции уже принятой отправки не должно
превращаться в новую отправку после отзыва прав.

`SENDING`/`UNKNOWN` означает неопределённый исход, а не разрешённый retry.
Потерянный HTTP-ответ может скрывать уже выполненное действие. Сначала
проверяются provider receipt, ledger/outbox/inbox и карточка. Не переключать
host и не повторять отправку автоматически только из-за timeout/502.

## Понятные ошибки оператору

Сохраняются фактические код и безопасное описание ответа API мессенджера
или внешнего proxy. JSON, HTML и plain text обрабатываются без вывода
сырого HTML/секретов. Если размер не сообщён сервером, предел не выдумывается.
Успешная доставка и ошибка сохранения результата различаются явно.

В штатных Nginx и Spring транспортные byte caps отключены; внутренние
проверки owner/hash/непустоты/количества и ресурсные пределы сохраняются.
Полный scope и V110: [ошибки загрузки](runbooks/message-upload-errors.md).
Наличие одного parser не отменяет проверку upload-init, binary upload,
provider send и сохранения delivery result как отдельных этапов.

## Эксплуатационная проверка

Проверять позитивные и отрицательные пути: свой/чужой канал, raw owner,
устаревший principal, CSRF, duplicate/replay, timeout после принятия,
отказ API/прокси и фактическую доставку файла. Изолированная приёмка не
заменяет live provider smoke. Восстановление:
[feedback-delivery-recovery.md](runbooks/feedback-delivery-recovery.md),
[child isolation](runbooks/child-transport-isolation.md),
[E2E smoke](runbooks/production-e2e-smoke.md).
