# 01-333 — Runtime checkpoint после снятия лимитов вложений

Дата: 02.12.2026 12:49 МСК. Среда: текущая Windows/Docker Desktop сессия.

Пользовательский промт (дословно): «да, убирай. как и говорил ранее: нужно обрабатывать ограничения, возвращаемые либо api мессенджера, либо стороннего nginx».
Продолжение: «продолжи».

Source checkpoint: 2026-12-02_124200_task-333_attachment-byte-caps-source.md.
Обновлены task-list и task-details/01-333: AI завершил, статус 🟣, приёмки ещё нет.
Stage/commit/push не выполнялись; HEAD/origin_main остаются
9e4a2ae657230eb035f4ce859de0971ef183d0bd.

Собран и применён образ iguana-panel:media-limits-9e4a2ae-r333-20261202,
sha256:2ecc008cd5593448fe06d7405c586928afdf3b1156d09860a30ff60af4d7d703.
Поочерёдно обновлены panel-web (756488b566b9), ops-worker (7833040df67b),
bot-runner (548385df8475). Все healthy, startup ERROR=0.
Env/mounts/pools сохранены; 12 JAR hashes совпали с проверенной сборкой.
Supervisor + 3 child JVM соответствуют активным каналам: 2 Telegram, 1 MAX.
Readiness через Nginx :8080 =200, выдаётся новый JS cache=r333.

До мутации проверены identities/config и свежий pg_dump с pg_restore --list.
Роль db-migrate успешно применила только V110; 109 прежних migration
fingerprints сохранены. Две CHECK теперь проверяют только положительный размер;
добавлена nullable delivery_error. Старые attachment size/hash/key не изменились.
Nginx/PG containers не пересоздавались; конфигурация Nginx не менялась.
Backfill, NetBox и диагностические provider sends/replay не выполнялись.

Rollback сохранён: upload-unlimited-43659af-r332-20261127,
sha256:a5630a94c2c64fbd7b8117552d9bbf930ee0ebb2d1f01e894268197788d7de48.
Guarded image-only rollback отдельно для каждой роли; БД автоматически не
восстанавливать и V110 не откатывать с потерей новых файлов. Старый runtime
может снова применять прежний cap к новым вложениям — это ограничение отката.

383 unique targeted panel tests + 572 bots + 212 Node = GREEN; skipped=0.
Полный Java suite и ручная проверка реальных API не выполнялись.
Первый build оборвался на Docker pipe/DeadlineExceeded до runtime-мутаций;
повторный build GREEN. Проверка supervisor исправлена по действующим каналам:
в этой среде нет активного VK-бота, нельзя требовать отдельную VK JVM.

Все отчёты, patch/source snapshots, fresh dump, old/new image manifests,
Compose overrides и review-commit.ps1:
C:/1C/backup/deploy-feedback-4ca73f33b-20261119/media-limits-9e4a2ae-r333-20261202.
