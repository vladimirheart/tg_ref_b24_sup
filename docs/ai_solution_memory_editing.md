# Редактирование AI Solution Memory

Проверено по исходникам 08.12.2026. Это legacy memory в AI Ops; scoped
KNOWLEDGE/MEMORY бизнесов и reviewed exact rules описаны отдельно в
[границах AI-данных](runbooks/ai-data-boundaries.md).

## В панели

Откройте AI Ops и блок AI Solution Memory, найдите материал по вопросу/ответу,
измените query_text/solution_text и сохраните. История позволяет посмотреть
изменения и вернуть выбранную версию. queryKey существующей записи стабилен.
Пометка review_required оставляет запись в workflow проверки.

Обновлённый текст может участвовать в retrieval, но само редактирование не
отменяет policy/права, не включает AI в диалоге и не даёт разрешения посылать
непроверенную переписку или вложения в LLM.

## HTTP-контракт

Маршруты реализованы в
[DialogAiOpsController](../spring-panel/src/main/java/com/example/panel/controller/DialogAiOpsController.java).
Требуются действующая авторизация, права соответствующего AI-раздела и CSRF
для изменений; не публиковать эти маршруты как анонимный integration API.

| Операция | Метод и путь |
| --- | --- |
| Список/поиск | `GET /api/dialogs/ai-solution-memory?limit=100&query=keyword` |
| Изменение | `POST /api/dialogs/ai-solution-memory/{queryKey}` |
| История | `GET /api/dialogs/ai-solution-memory/{queryKey}/history?limit=20` |
| Возврат версии | `POST /api/dialogs/ai-solution-memory/{queryKey}/rollback` |

Пример тела изменения:

```json
{"query_text":"Проверенный вопрос","solution_text":"Проверенный ответ","review_required":false}
```

Тело возврата версии содержит `history_id` выбранной записи. После отказа или
конфликта перечитайте состояние; не считать сохранение успешным только по
закрытию формы. Историю и audit сохраняют по политике продукта.
