# Уведомления Telegram/VK в служебный чат

Проверено по исходникам 08.12.2026. Документ описывает совместимый legacy
outbound path; действия оператора выполняются только из панели:
[panel-only-operator-actions.md](panel-only-operator-actions.md).

## Поведение

Telegram и VK legacy сводки созданных обращений, relay ответов клиентов,
уведомления о запросах разблокировки и digest используют только canonical
channel.support_chat_id. APP_BOT_CHANNEL_ID/старые properties channelId служат
идентификатором записи панели и не могут подставляться как внешний получатель.
Нет support chat — нет отправки; сохранённая заявка/история этим не отменяется.
Для Telegram принимается canonical signed nonzero int64, включая negative group
ID; для VK — canonical positive int32 peer. Whitespace/leading zeros/plus/overflow
не нормализуются в другой внешний адрес.

SupportChatDeliveryService фиксирует channel/platform/token fingerprint/recipient
до I/O; перед каждым SDK handoff выполняет существующие uncached signed
authorize-sender и authorize-support-chat. Затем повторно сверяет локальные
channel/platform/active/token/recipient. Отозванный sender, смена привязки,
получателя или токена, old/unavailable backend и malformed decision запрещают
отправку. Target не переключается в новый чат на retry/fallback. API secrets и
provider tokens не включаются в target diagnostics.

Перед materialize Telegram file требуется admission, затем fresh admission
после file I/O и перед preferred SDK method. После явного Telegram400 возможен
document fallback с новой проверкой того же target. 403/429/5xx/transport failure
и потеря HTTP response не вызывают автоматический fallback/resend. Временный
файл очищается во всех завершениях, включая успешную preferred отправку.
Durable service-chat recovery/outbox этот шаг не добавляет; недоставленное
служебное уведомление не означает повторное создание или отправку клиенту.

MAX service-chat уведомления уже проходили MessagingService/R291 и не меняются.
Selected BUSINESS/GENERAL questionnaire, ticket ownership, rating/delivery
receipts и sourceLink этим не переопределяются. Inbound group/operator reply/confirm запрещены; это отдельный
контракт от исходящих служебных уведомлений.

## Выпуск и проверка

Использовать совместимые backend и все child JAR из проверенного source.
Master/signing/principals и exact service-chat admission должны согласоваться.
Порядок: [child transport](child-transport-isolation.md),
[контроль выпуска](production-launch-checklist.md).

На тестовых Telegram/VK получателях проверить сводку с номером обращения,
relay клиентского сообщения, файл и unblock/digest. Отдельно проверить
отказ для старого support_chat_id, отозванного sender и изменения токена.
Явный отказ API и неизвестный исход проверять раздельно: последний не
разрешает fallback/resend. MAX использует MessagingService с теми же
owner/recipient принципами, но собственным provider adapter.
