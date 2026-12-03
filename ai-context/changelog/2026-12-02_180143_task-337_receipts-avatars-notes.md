# 01-337 — Подтверждения через proxy, аватарки и заметки в диалоге

Дата: 02.12.2026 18:01 МСК. Статус: 🟣 ожидается ручная приёмка.

Промты пользователя:

> сделал тестовое обращение
>
> 1. клиенту не пришёл номер обращения, да и вообще никакого сообщения о приёмке диалога
> 2. при добавлении или передаче диалога, аватарки пользователей не отображаются, но если сотрудник уже добавлен - аватарка есть
>
> и ещё: нужна возможность создавать заметки из самого диалога. форма нужна такая-же, но с карточки диалога пользователя не уводить!

Уточнение: «оставить прокси, но ответ должен быть доставлен в любом случае».

Причина пропущенного подтверждения: HTML502 от настроенного Telegram-прокси;
раннее ожидание номера в child также завершалось до канонической регистрации.
Создана постоянная очередь V111, атомарная с ticket registration. Worker читает
канонический номер после commit, фиксирует его и повторяет подтверждение через
тот же proxy до provider ack, с lease/restart/backoff/Retry-After.
Прямого Telegram fallback нет. PARENT_V1 marker отделяет новых producers от старых
child versions при rolling update. At-least-once допускает дубликат receipt после
потерянного ack; политика повторов операторских сообщений не изменена.
Правило15 дополнено этим явным receipt-only исключением.

Picker кандидатов использует typed ID/username для профиля; числовой scalar
назначения сохраняется строкой без округления, eligibility прежняя. Профили
видимых кандидатов загружаются ограниченно; global directory fallback отсутствует.

В «Заметки» добавлена «Новая заметка». Существующая форма переиспользуется в
same-origin iframe внутри native dialog: поля/attachments/links/custom fields и
общий save helper сохранены. PAGE_DIALOGS+PAGE_KNOWLEDGE_BASE/CSRF/passport gates,
origin/source/context/current-view guards. Customer draft/files/card сохраняются,
ошибка оставляет форму открытой. Secure random context работает и на LAN HTTP.
Изменены controller/security/templates/static JS/CSS, core/Telegram/VK/MAX receipt
contracts, integration ingestion, transport/parser, V111, targeted tests и QA harness.

Fresh baseline HEAD=origin/main=218187c0923dfc65d4c34d4ffec4fe514d022323.
Sandbox и trial доказали те же source changes до применения в основной checkout.
Panel Java107, bot Java504, Node262, browser4 actual-page группы light/dark desktop/
mobile на insecure HTTP: failures/skipped0. PostgreSQL full111-chain, transaction/
retry/concurrency/ownership, MVC permissions/framing и сохранение drafts проверены.
Package/Java17/SRI/JAR checks GREEN; полный Java suite не запускался.

Текущая Windows/Docker Desktop сессия: V111 выполнена отдельно,110 прежних Flyway
fingerprints сохранены. Затем worker/web/runner обновлены на image
iguana-panel:dialog-receipts-218187c-r337-r2-20261202,
sha256:185b33f16b9e055f2ed00816baa853791bf5840cad1310d2387d542a59c1269e.
Все3 роли healthy,12 JAR hashes совпали,3child JVM, HTTP readiness200 и static assets
совпадают с проверенной сборкой. Env/mounts/Nginx/PG identities/config сохранены.
Migrator до HTTP UI fix использовал r337 image sha256:dea13dcfbb5f82a66ca7a5f255a59f7b73a89cf69aa2f523cd9eea595db5ef39
с идентичной V111; миграцию не повторять.

Guarded восстановление только пропущенного №20261202-001: SENT с первой попытки,
02.12.2026 18:01:10 МСК, положительный Telegram message ID. Proxy сохранён.
Это API ack; чтение клиентом не проверялось. Массового backfill/replay операторских
ответов, новых provider test sends, NetBox mutations не было.

Fresh dump/restore-list, release/rollback configs и old images сохранены:
web r336 dialogs-8dd6ea8, worker/runner r333 media-limits-9e4a2ae.
Web rollback не останавливает новую очередь; backend rollback требует сохранения
V111/receipts и оценки новых marked events, предпочтителен fix-forward.
Rollback не выполнялся. Точные identities, checks, rollback pointers и manual
acceptance — ai-context/tasks/task-details/01-337.md.

Артефакты вне repo: C:/1C/backup/deploy-feedback-4ca73f33b-20261119/dialogs-218187c-r337-20261202.
Source archive/manifests, reports/screenshots, runtime/receipt checkpoints,
image/JAR, backup и guarded review-commit.ps1 сохранены.
source_applied=true; staged/committed/pushed=false. Ручная приёмка не получена.
