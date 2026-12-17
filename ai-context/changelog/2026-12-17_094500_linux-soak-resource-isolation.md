# Продолжение проверки CI, recovery и длительной нагрузки

Промты пользователя:
- «твоя работа остановилась из-за отсутствия токенов. токены доступны -  продолжи с места остановки».
- «освобождать больше некуда. один только vmmemwsl потребляет полее 4-х гигов».
- «если требуется, то можешь остановить рабочие панель и ботов - их на текущий момент не использую».

Baseline и свежий GitHub main: `b20cb2f9dbe59f088aa8b336447c447e04d62746`.
Исходники по-прежнему только в отдельном checkout; source_applied=false,
staged=false, committed=false, pushed=false, deployment=false.

- 46 targeted GREEN на Windows v7 и Linux v5. В том числе последняя
  регрессия сериализации самого первого stop/start. Поведенческая пара
  baseline RED / candidate GREEN сохранена отдельно.
- Native probe v5 поднял три настоящие JVM, но корректно завершился RED:
  SINGLE_BUSINESS не соответствует v4 shared questionnaire. Fixture изменён
  на EXPLICIT_SELECTION и воспроизводит выбор реальной кнопки гостем.
  Исправлены также регистр SDK getme и нулевая длительность polling probe;
  шесть Python protocol/telemetry tests GREEN. Защиты scope/provisioning сохранены.
- Shutdown тестового приложения обнаруживал java-bot выше временного каталога
  и удалил три устаревших PID-файла только в тестовом checkout. Их точные
  baseline bytes восстановлены; каждому nonce теперь создаётся собственный
  java-bot, чтобы cleanup не выходил из fixture. Основной checkout не менялся.
- По прямому разрешению пользователя остановлены точные старые runner,
  panel-web и ops-worker с image9e935. PostgreSQL/очереди/хранилище/мониторинг
  работают. Checkpoint ID/image и отдельный guarded restore сохранены снаружи.
  Перед финальным ответом приложение требуется восстановить/проверенно обновить.
- Подготовлен Linux controller: собственный network=none, nonce/label guard,
  только его инфраструктура разделяет loopback namespace. Внешней сети нет.
  Native JVM размещаются внутри WSL VM, а не рядом в Windows. Сохранены
  standalone сценарий и прежние параметры короткого обязательного release gate.
- Soak ограничен heap384m web/worker, heap192m child, JVM CPU heuristics2;
  controller имеет 3072m/3CPU, без swap. JDBC15/6 и child5/20 сохраняются.
  Память/GC и controller cgroup OOM фиксируются; отдельный launcher наблюдает
  доступную RAM Windows и очищает только собственные nonce-ресурсы при сбое.
- В полный release gate включены Python protocol tests. Документация дополнена
  процедурой Linux controller и границами замера; 110 документов/1157 ссылок,
  ошибок нет. Глобальные WSL settings, cache flush и production pools не менялись.

Linux probe v6 выполняется. Полный clean release, 1800 секунд soak,
guarded source apply и новая установка ещё не выполнены и не объявляются GREEN.
Evidence: `C:\1C\backup\audit-next-388-390-20261216`.
