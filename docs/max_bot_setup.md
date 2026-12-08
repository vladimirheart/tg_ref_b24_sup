# Настройка MAX-канала

Актуально на 08.12.2026. Обычный runtime MAX использует polling. Public webhook
нужен только при явно выбранном поддерживаемом webhook-сценарии.

## Канал и анкета

1. Получите действующий токен бота у провайдера.
2. Откройте настройки каналов, создайте канал платформы MAX и сохраните credentials.
3. Назначьте анкету и настройте маршрутизацию бизнеса/GENERAL и доступ операторов.
4. Запустите канал штатной кнопкой; фактическим запуском child владеет bot-runner.

Для работы нужны подготовленные scoped SQL/Rabbit credentials и доступ к
internal API. Токен провайдера и transport principal выполняют разные функции.
Не запускайте вручную второй процесс того же канала рядом с supervisor.

## Если выбран webhook

Public URL направляется в backend: `/webhooks/max/{channelId}`.
Backend проверяет маршрут/секрет и передаёт событие внутреннему listener.
Не публикуйте child port вместо backend. Подписку, update types и secret
согласуйте с фактическим режимом/MAX API, а не с устаревшим примером команды.

## Проверка

На согласованном тестовом канале проверьте старт, анкету, номер обращения,
первый текст до вопросов, следующие сообщения, файлы и ответ оператора.
Сравните canonical channel/platform, видимость обращения и provider receipt.
Для forwarded/reply media проверьте выбранные файлы и их контекст отдельно.
QNR_SERVICE означает отказ сервиса анкеты; healthy child не доказывает его готовность.

[Runtime contract](BOT_RUNTIME_CONTRACT.md) · [MAX media](runbooks/max-linked-questionnaire-media.md)
· [восстановление анкеты](runbooks/questionnaire-runtime-recovery.md).
