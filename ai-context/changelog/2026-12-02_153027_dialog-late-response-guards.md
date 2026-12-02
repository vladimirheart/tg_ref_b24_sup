# 01-335 — Карточки диалогов защищены от поздних ответов

Дата: 02.12.2026 15:30 МСК.

Пользовательский промт (дословно):

```text
исправляй, чтобы не поймать такую ошибку
```

Контекст: подтверждено повторное открытие А поздним результатом закрытия,
переоткрытия или spam после переключения на Б. Общее решение добавляет
generation каждого открытия modal/workspace, включая возврат А → Б → А.
Исходная backend-команда завершается; старый success/error не меняет другую
карточку, её URL, ответственного, ленту, черновик, файлы и состояние кнопок.
Поздние уведомления относятся к исходному номеру обращения.

Generation guards охватывают детали/загрузку, закрытие/reopen/spam/take,
workspace open/refresh/section/load-more, отправку текста и файлов. Refresh
текущего view сохраняет composer. Отправленный текст/набор файлов очищается
только при актуальном открытии; введённые позже текст и вложения сохраняются.
Новая карточка может отправлять, пока старый запрос завершается; старый finally
не освобождает controls нового запроса и не отменяет readonly.

Baseline HEAD=origin/main: 463f9b5242a28d26ce9b436f84b7fa51229afd2b, clean.
Detached sandbox: C:/Users/sushi/.codex/tmp/tg-dialog-context-20261202.
Baseline Node 223/223, итог 262/262 с 39 новыми cases. Baseline RED отдельно
воспроизведён. Старые query/CSRF/opaque-ID и delivery assertions сохранены;
function extraction fixtures получили новые production helper dependencies.
Maven main/test compilation, Sass и 12 MVC cases GREEN. CSS/Java/API/SQL/права
не изменялись. Полный Java suite и production manual acceptance не заявляются.

Браузер actual MVC + production assets: 42 cases GREEN; проверены success/403,
А → Б, А → Б → А, закрытую карточку, pending send и новые drafts/files в обеих
темах. JAR resources/jar/repackage GREEN. Итог browser/JAR/source bytes и фактический source_applied фиксируются
guarded operator в target/dialog-context-335-apply.json; артефакты ignored.
Первый browser harness остановлен: ожидание запроса было без timeout; добавлена
ограниченная диагностика. Второй прогон остановлен после уточнения readonly
cleanup; финальный прогон проверяет неизменность SHA всех runtime sources.

Stage/commit/push/deploy/migrations не выполняются. Production на другой машине;
БД, контейнеры, боты и внешние API не использовались. Статус при завершении 🟣,
приёмка пользователем ещё требуется.
