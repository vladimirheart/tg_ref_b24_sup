# ВосстановлениеTelegram и очередь оценки —01-355

Промты пользователя:

> твоя работа остановилась из-за отсутствия токенов. сейчас токены доступны - продолжи с места остановки.
> и забери ещё одну проблему: оооочень долго соображают боты

> твоя работа остановилась из-за отсутствия токенов. сейчас токены доступны - продолжи с места остановки.\
> и забери ещё одну проблему: оооочень долго соображают боты

Уточнение:

> тестировал на боте tst. последние сообщения. да, и после закрытия не пришёл запрос на оценку, не связано-ли это с переходом на java 25 - возможно некоторые функции нужно перепроверить

Продолжение:

> твоя работа остановилась из-за непредвиденной ошибки. продолжи с места остановки

## Причины и изменение

На tst подтверждены proxy502/TLS/connection refused. Pending request88 создан
при закрытии15:14UTC, outbox20:18UTC, provider acceptance отсутствует. У всех
11целейPrometheus, включая себя, общий gap примерно15:14–20:17UTC; это пауза
среды/времени, конкретная причина сна/WSL не установлена. ТекущаяБД без блокировок.
Гипотеза регрессииJava25 не подтвердилась в проверенных функциях.

Добавлены TelegramEndpointOptions/PollingClient/ResilientTelegramBotSession,
подключены SupportBot/Lifecycle. Proxy primary сохраняется, fallback officialAPI,
один polling offset и восстановление primary по успешному probe через60s.
HTTP5xx/IO переключают read,429retry_after и auth ошибки не обходятся; неизвестные
записи не replay. Network profile/canonical identity и guards неизменны.
Файлы читаются с выбранного metadata route. Ошибки provider receipt логируются
без токена/тела/HTML. Poll close прерывает HTTP до SDK reader lock.
Feedback scheduler5s вместо2min, outbox/provenance/expiry/locks прежние.
Новый runbook и ссылка каталога описывают диагностику и ограничения повторов.

## Проверки

846 bot cases +7 panel feedback cases наJava25 GREEN. Telegram/VK/MAX анкеты,
media/receipts/auth/identity,10 loopback recovery cases: offset, primary recovery,
400/401/403/409/429, no uncertain write replay, exhausted routes, in-flight close.
Sandbox RED: builder.allowedUpdates(null) SDK отвергаетnull; используется
поддерживающийnull constructor, повторGREEN. Рабочие файлы применены послеGREEN.
Source/operator guards также остановили применение при отсутствии docs catalog
link; ссылка добавлена до source apply. Docs102/1093 иENV catalog GREEN.
API protections и существующие tests не ослаблялись.

Baseline HEAD/origin:`7d72689eb706088fd797858327efa69858237b99`.
Image:`sha256:58d23190bbdb67d3ecc2a9ffbc79f1335a00b73b1da8da01b4e8096ff0ca2a26` (`iguana-panel:bot-355-7d72689e-20261209`).
Worker:`75c687b545a8a199ad1c46619941116d56a2c157e9676a23d070118da1319c75`; runner:`040b95cdd1b4e15aefc68786617f397ba931c55fd27996bc9cff52fdc9064d27`.
JARs проверены в containers и3child JVM;2Telegram ingress owners активны.
SDK/core/libraries/VK/MAXbytes прежние; заменены только Telegramclasses и один
worker schedulerclass. Web354 иinfracontainer IDs/images сохранены.
ENV/mounts/JDBCpools и schema113fingerprint прежние; DBmigration/backfill нет.
Readiness200,idle-in-transaction0,lock-waiters0. Старые requests87/88uncertain
не повторялись. ИзQA не отправлялись реальные сообщения. Proxyconfig сохранён.

Rollback worker354/runnerjava25 images и overrides сохранены; откат не выполнялся.
В процессе возобновления DockerEngine был недоступен, DockerDesktop запущен до
rollout; это отдельный runtime restart, а не утверждение о причине исходногоgap.

source_applied=true; deployment=true; db_migration=false; staged=false;
committed=false; pushed=false; acceptance=false.

Evidence и source bundles:`C:\1C\backup\deploy-feedback-4ca73f33b-20261119\autoclose-5709623-r339-20261203\bot-latency-355-20261208`.
