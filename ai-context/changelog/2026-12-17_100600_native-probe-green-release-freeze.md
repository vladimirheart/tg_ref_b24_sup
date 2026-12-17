# Native probe GREEN и начало полного выпуска

Промты пользователя:
- «делай 1-3 пункты».
- «освобождать больше некуда. один только vmmemwsl потребляет полее 4-х гигов».
- «если требуется, то можешь остановить рабочие панель и ботов - их на текущий момент не использую».

В отдельном checkout завершена короткая изолированная native проба v8:
60 секунд смешанной нагрузки, 10 операторов, Telegram ×2/MAX ×1,
9 native гостей с номерами, 29 broker-регистраций, файлы/SSE/CSV,
ошибок нет, финальные idle-in-transaction и lock-waiters 0/0.
Контроллер не получил OOM, минимальная доступная RAM Windows — 441 МиБ.
Это bootstrap proof стенда, а не требуемые 1800 секунд и не предельная ёмкость.

Зафиксированы дополнения fixture: фактические текстовые кнопки бизнеса,
добавленная Telegram подсказка к свободному ответу, EXPLICIT_SELECTION,
нулевой polling probe и регистр SDK метода. Восемь Python contract/telemetry
тестов GREEN; включены в полный release gate. Добавлены OS RSS/CPU/JStat,
controller cgroup events и диагностический preview только синтетических ответов.

При network=none контроллеру задан разрешаемый локально hostname, RabbitMQ
использует rabbit@localhost. После этого startup AMQP не имел прежних задержек.
Причина предыдущей задержки не объявляется production-дефектом проекта.
Tools image согласован с JDK digest из production Dockerfile. Фактический
Docker runtime и tools image — Temurin25.0.5.1; Windows build JDK —25.0.2.
Сходство номеров в имени operator не доказывает версию runtime.

Во время разрешённого обслуживания однократно освобождён чистый файловый кеш
WSL: Cached2.94→0.44 ГБ, без удаления файлов/данных и без изменения WSL settings.
Для запаса памяти project Grafana UI временно остановлен; сбор метрик и журналов
сохранён. Точные четыре контейнера/image IDs находятся в maintenance checkpoint.
Внешняя последовательная процедура включает guarded restore в finally.

Следующая фаза: полный clean verified release, затем 1800 секунд native soak
на его точных JAR. Source inputs замораживаются до окончания проверок.
Baseline b20cb2f9dbe59f088aa8b336447c447e04d62746; основной checkout ещё чист.
source_applied=false, staged=false, committed=false, pushed=false,
deployment=false; рабочие app containers временно остановлены.
Evidence: C:\1C\backup\audit-next-388-390-20261216.
