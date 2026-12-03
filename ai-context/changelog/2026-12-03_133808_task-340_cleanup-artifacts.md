# 01-340 — Очистка устаревших проектных temp и backup outputs

Дата:03.12.2026 13:38 МСК. Статус:🟣 ожидается ручная приёмка.

Промт пользователя: «опять темпов да бекапов развелось. почисть ненужные».

Fresh fetch: HEAD=origin/main=bb77e072b09fcd3ad4be54714df8ea85828b5bc6,
checkout/index clean. Commit339 подтверждён без автоматической ручной приёмки.

Удалены39 старых detached проверочных копий,511 временных/build/release каталогов
и443 JAR duplicates. Все993 manifest actions завершены, отказов0.
Sweep освободил50.55ГиБ; snapshot свободного местаC:97.86ГиБ.

Уникальные source/config/report изменения сохранены в одном архиве62.44МиБ:
cleanup-340-retained.zip с SHA256/CRC, original path mapping, pinned Git HEAD,
deleted-path list и patches. Архив проверен до/после и доступен владельцу/System/Admins.
Новая полная копия source/DB ради cleanup не создавалась.

Очистка ограничена собственными project Temp, sibling worktrees, .tmp,
старыми runtime/releases и промежуточными outputs deploy-feedback.
Boundary/content/registration/ancestry/staged/reparse/active process/Docker references
проверены перед удалением. Git worktrees удалены черезgit, остальные paths через
PowerShell -LiteralPath; cross-shell filesystem deletion и global prune отсутствуют.

Сохранены current release339/rollback5709623, актуальные DB dumps, все Docker
images/containers/volumes/application data и используемые Compose/env файлы.
Две copies оставлены: storage-availability-test с отдельной Git history и
storage-quarantine-rehearsal с2 reparse points. Они не удалялись рекурсивно.

Post-check:40 Compose files byte-identical,3 resolved models одинаковы,
20 container identities/images/running states прежние; health checks healthy,
panel readiness200. Код приложения, deploy, DB и настройки не менялись.
Репозиторий изменён только для metadata340; staged/committed/pushed=false.
Функциональные тесты не требуются для удаления подтверждённых outputs;
parser/manifest/hash/runtime/config проверки выполнены.

Точные plan/result/summary, компактный retained archive и review script:
C:/1C/backup/deploy-feedback-4ca73f33b-20261119/autoclose-5709623-r339-20261203.
Новый служебный worktree340 используется только для validated metadata и
удаляется после сравнения сmain. Ручная приёмка пока не получена.
