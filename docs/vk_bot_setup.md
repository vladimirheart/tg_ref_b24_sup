# Настройка VK-канала

Актуально на 08.12.2026.

1. Подготовьте community credentials с нужными провайдеру правами сообщений.
2. Создайте VK-канал в настройках панели; сохраните токен и идентификаторы
   сообщества/маршрута в полях соответствующего адаптера.
3. Назначьте анкету, бизнес/GENERAL policy и права операторов.
4. Запустите child через штатный supervisor и проверьте его состояние.

Provider token не заменяет scoped SQL/Rabbit principal и internal auth.
Ручные platform environment keys относятся к специальному runtime-сценарию;
обычная настройка active channel выполняется через backend, без отдельной `.db`.

Обычный supervisor-контур использует long-poll. Edge template сохраняет
compatibility route `/webhooks/vk/<groupId>` → `bot-vk:8080/callbacks/vk/<groupId>`.
Static bot-vk отсутствует в canonical Compose: этот route не является готовым
relay к динамическому child. Для специального callback-развёртывания отдельно
проверяются topology, confirmation/secret и единственный ingress owner.
Не публикуйте child-порт напрямую и не запускайте два consumers одного канала.

После запуска проверьте входящий текст до анкеты, саму анкету, создание и номер
обращения, видимость в правильной очереди, следующий текст/файл и ответ оператора.
Отказ API/прокси и неизвестный исход разбирайте по receipt/delivery state;
повторная отправка не следует автоматически из тайм-аута панели.

[Runtime contract](BOT_RUNTIME_CONTRACT.md) · [public/internal boundary](integration-contract-hardening.md)
· [ошибки файлов](runbooks/message-upload-errors.md).
