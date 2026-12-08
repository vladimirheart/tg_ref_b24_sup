# MAX: пересылки и ответы с вложениями

Проверено по исходникам 08.12.2026. Относится к выбранному v4 вопроснику
в BUSINESS/GENERAL; не означает включение его rollout flags в любой среде.

## Приём и отображение

Поддерживаются прямой файл, пересылка с файлами и новые файлы в ответе:
document/photo/audio/video. Сохраняется ограничение количества — до 10
файлов на обращение. Прежний локальный byte cap 10 МиБ снят; подробности
ответов API/прокси и V110: [message-upload-errors.md](message-upload-errors.md).

При пересылке источник — canonical `link.message.attachments`, при ответе —
внешний `body.attachments`. Цитируемые файлы не скачиваются как новые.
Смешанные direct/forward batches, неверная форма ссылки и отсутствие точного
строкового MID отклоняются до download/CAS. Проверки trusted host, фактической
длины/hash, количества и актуального owning root остаются.

`sourceLink` содержит forward/reply, MID и доступные данные исходного автора.
Это контекст, а не полномочия; владелец обращения — actual sender.
Большие IDs сохраняются строками. MID не превращается в исполняемый URL.
Панель отображает контекст после прежних READ/scope проверок, через escaped
HTML/textContent.

Initial свободный ответ сохраняется через session CAS/journal; после
публикации используются frozen root admission и immutable outbox batch.
`selected_media_batch.max_linked.v1` и `max_linked.v1:<type>` требуют
совместимого backend/child. V87 добавила nullable source_link_json;
старые NULL записи остаются допустимыми, backfill не нужен.

## Повтор, блокировки и отказы

Подпись охватывает исходные bytes и контекст. Повтор принятого события не
должен заново скачивать файл, создавать history/metadata или посылать клиенту.
Legacy/generic путь не должен обходить selected-media admission.
Channel удерживается FOR SHARE, ticket/active — FOR UPDATE; повышение общего
channel lock до UPDATE при параллельном ingress создаёт deadlock.

После отзыва principal, смены channel/root/business или исчерпания числа
вложений новый приём запрещён. При недоступном API/хранилище сохранять
очищенную фактическую ошибку. Не повторять неопределённую отправку на другом host.

## Изолированная проверка

Текущие исходники требуют JDK 25 и локальный Linux Docker. На отдельном clean
checkout можно запустить:

```powershell
powershell.exe -NoProfile -File .\java-bot\bot-feedback-acceptance\run-max-media-acceptance.ps1
```

`-ValidateOnly` проверяет подготовку/контракты и не заменяет PostgreSQL/Rabbit
приёмку. Runner создаёт свои контейнеры с identity/nonce guards и loopback
relay; не направлять его на рабочие datasource/broker. Состав тестов и текущие
ожидания брать из runner того же commit; старое число cases не является
критерием полноты нового исходника.

Матрица: forward/reply до и после создания root, скрытый автор, новый и
цитируемый файл, replay, параллельные roots, последний slot, revoke/rebind,
READ revoke, сохранность существующих контейнеров. Live MAX/provider smoke
проверяется отдельно тестовым клиентом. См.
[acceptance module](../../java-bot/bot-feedback-acceptance/README.md).
