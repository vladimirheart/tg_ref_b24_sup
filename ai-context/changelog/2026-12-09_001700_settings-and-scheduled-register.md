# Настройки оформления и реестр обращений —01-354

Промт пользователя:

из настроек оформления панели куда-то пропали настройки меток бизнеса и статусов клиента, хотя они есть и используются в панели.

в настройках "конструктор автоотчётов" не сохраняет измненеия, да и в целом выглядит непонятно - что конструировать, какие ограничения отправки и т.п. не сильно стало похоже на бизнес-отчёт.

наличие блока "Настройка вводимых данных" вызывает вопросы целесообразности


Уточнения пользователя:

- Подробный реестр обращений с выгрузкой
- Убрать этот блок из настроек
- Выгрузка в панели и автоматическая отправка по расписанию

## Изменения

- Исправлен порядок bootstrap/runtime settings: явный readiness event вместо гонки
  DOMContentLoaded. Восстановлены business styles и каталог используемых статусов,
  сохранены appearance permissions. Убрана демонстрация вводимых данных.
- Реестр обращений: preview20, CSV1000строк,1–366дней, описание до10000символов;
  ограничения явно показаны. BUSINESS scope с текущими grants/owner, FIO/номера,
  MSK/UTF8BOM, защита формулCSV; внутренние сообщения в файл не включаются.
- Настоящая автоотправка Telegram по ежедневному/недельному/месячному расписанию;
  revision/owner/activation серверные, старые drafts не включаются.
- Durable очередь113 unique revision/slot, commit claim до генерации/provider,
  live права/канал recheck, отмена устаревших,429retry, uncertain без автодубля.
- Save busy/error/reload roundtrip, выбор загружаемых справочников не теряется,
  подготовлены актуальные operator/runtime/settings/schema docs и browser QA.

## Проверки и поставка

149 Java,8 Node,8 browser cases GREEN. Baseline race RED воспроизведён
на настоящем ThymeleafHTML и тех же fixture данных. Test PostgreSQL изолированная.
Существующие source contract mismatches сохранены в evidence отдельно; права,
scope/provenance/БД ограничения не ослаблялись. Основной checkout изменён только
после GREEN, staging/commit/push не выполнялись.

Baseline HEAD/origin:7d72689eb706088fd797858327efa69858237b99.
Image:`sha256:805d26d50c916a1abe5b1a1f3256d3dfe9eac579b14f6b84f96bc69f9f90a7a2` (`iguana-panel:settings-354-7d72689e-20261209`).
Web:`92dc9e1ced97996377b18e088094317d65db16ac80f549e263bfdb96e9ce2fa4`; worker:`ddb7f24c7e884cdfc2a67c55d78d66cdce852c840302825b5121aa64acbc2987`.
V113 применена отдельным db-migrate;112 прежних записей fingerprint совпадает.
Full dump и предыдущие образы сохранены. HTTP/static/readiness GREEN.
Runner/infra не менялись; ENV/mounts/pools сохранены. Старые рассылки не включались,
реальных отправок из QA не было. Ручная приёмка пользователем не заявлена.

source_applied=true; deployment=true; db_migration=true; staged=false;
committed=false; pushed=false; acceptance=false.

Evidence:`C:\1C\backup\deploy-feedback-4ca73f33b-20261119\autoclose-5709623-r339-20261203\settings-354-20261208`.
