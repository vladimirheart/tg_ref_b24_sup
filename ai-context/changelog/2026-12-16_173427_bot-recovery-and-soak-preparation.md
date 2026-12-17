# CI, восстановление ботов и подготовка длительного прогона

Промт пользователя: «делай 1-3 пункты».
Дополнительный ответ о памяти: «Освобожу память».

Baseline: `b20cb2f9dbe59f088aa8b336447c447e04d62746`.
Работа выполнена в `tg_ref_b24_sup-bot-recovery-389`; source apply=false,
staged=false, committed=false, pushed=false, deployment=false на момент записи.

- Исправлено platform-specific ожидание Maven Wrapper: Windows `mvnw.cmd`,
  Linux `./mvnw`. Linux CI baseline: run 49794517480, job 153410364434,
  18426 тестов и один failure этого ожидания. Новый удалённый CI ещё не запущен.
- Lifecycle supervisor сериализует операции канала, сохраняет generation
  намерения, ограниченный exponential backoff, отмену при stop/shutdown,
  проверку физического процесса и свежего channel/credential. Фоновая работа
  принадлежит BOT_RUNNER/PROCESS_LOCAL и отдельному single-flight executor.
- Неудачный owned Process удерживается до подтверждённого завершения.
  Фоновый recovery не сигналит неизвестный PID и не вызывает legacy MAX
  port killer. Транзакция чтения канала заканчивается до запуска.
- Добавлены тесты lifecycle/admission и интеграция с настоящим child JVM.
  Последняя пара на одинаковом bytecode: старая сборка RED (после двух попыток
  восстановления нет), кандидат GREEN (три отказа API, затем готовый процесс,
  один живой PID, manual stop без воскрешения и cleanup после shutdown).
- Windows targeted v6: 45 GREEN; Linux v4: 45 GREEN до последней review-правки
  сериализации первого stop. Для этой правки добавлена отдельная регрессия;
  её выполнение и полный release остаются обязательными следующими проверками.
- Readiness crash fixture моделирует crash через Runtime.halt вместо
  неопределённой длительности orderly shutdown. Ожидания readiness сохранены.
  Интеграция ожидает также публикацию PID-файла, а не только ready map.
- Добавлены настройки recovery, runbook, ссылки и индекс ENV. Проверка
  документации: 110 документов, 1157 локальных ссылок, ошибок нет.
- Подготовлен opt-in `audit-soak-390.py`: реальные Telegram ×2/MAX ×1,
  private provider fixture, scoped SQL/API/AMQP, память/CPU/jstat GC,
  пятиминутные интервалы задержек и отдельный 80-строчный CSV-срез.
  Базовый короткий load gate сохраняет прежний профиль через no-op hooks.
  Синтаксис Python проверен, короткий bootstrap probe запущен; длительного
  GREEN ещё нет. Временные RED и результаты сохраняются вне Git.

Доказательства: `C:\1C\backup\audit-next-388-390-20261216`.
Рабочие пулы/квоты PostgreSQL и live-контейнеры не менялись.
