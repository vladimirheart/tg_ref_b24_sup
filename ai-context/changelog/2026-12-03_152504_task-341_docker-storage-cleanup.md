# 03.12.2026 15:25 МСК — Очистка Docker-хранилища (01-341)

Промты пользователя:
- «а то, что докер диск весит почти 120 гигов? откуда столько?»
- «делай» — разрешение выполнить предложенную очистку старых образов и кэша,
  сохранив рабочие версии и актуальный откат, затем проверить возможность сжатия VHDX.

Удалены104 неиспользуемых устаревших project images (221 тег), очищен старый builder
cache с одноразовым бюджетом10GB. Сохранены образы существующих контейнеров, недавние
версии/rollback, local alias и сторонние images. Общий image/system prune не выполнялся.
Внутри Docker занято51.2ГиБ вместо примерно112ГиБ. Выполнен online TRIM.
VHDX118.6ГиБ пока не уменьшен: Windows отказала Get-VHD в доступе текущему процессу.
Подготовлен guarded admin script; проверены parser/dry-run/отказ до остановки без прав.
Сжатие и restart не выполнялись, остаются отдельным незавершённым шагом01-341.

Post-check:20 контейнеров без пересоздания/перезапуска,11 volumes,40 config hashes,
33 protected image identities/tags сохранены; LAN readiness200. Loopback wslrelay
имеет отдельный timeout; внутри Docker Nginx/backend отвечают нормально.

Файлы проекта: ai-context/tasks/task-list.md, ai-context/tasks/task-details/01-341.md
и этот changelog. Application source/Engine GC configuration не менялись. Metadata
сначала проверена в sparse detached sandbox; main применён под exact guards.
Предыдущие незакоммиченные metadata340 сохранены; staging/commit/push/deploy=false.
