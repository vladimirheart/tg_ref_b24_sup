# Конфигурация Iguana

Актуально на 08.12.2026. Конфигурация установки, персональные предпочтения и
секреты имеют разные источники; их нельзя заменять одной общей JSON-копией.

## Источники и приоритет

1. POM и Dockerfiles задают сборку/Java и dependencies.
2. `application.yml` содержит Spring defaults и ссылки на environment.
3. Compose задаёт service-specific environment, профили, mounts и flags.
4. `.env` подставляет значения в helper scripts/Compose. Фактический набор
   overrides установки важнее предположений по одному базовому файлу.
5. Shared settings и runtime secrets читаются из выбранного `SHARED_CONFIG_DIR`.
6. Бизнес-сущности, права и персональные preference payloads живут в PostgreSQL.

Рабочий `.env` не публикуется. `.env.example` содержит примеры для разных
сценариев, а не готовые production credentials. Не выводите полный resolved
Compose config в общий журнал: он может содержать значения секретов.

## Постоянное хранилище конфигурации

Default Compose mount shared config находится вне checkout:
`../iguana-runtime/tg_ref_b24_sup/shared-config`. Путь можно изменить через
`IGUANA_SHARED_CONFIG_DIR`. Внутри контейнера это `/opt/iguana/config/shared`.
Проверьте фактический mount до обновления. Git-обновление не должно заменять
рабочий `settings.json` файлом-примером.

| Данные | Владелец |
| --- | --- |
| Общие справочники и настройки | Shared config и соответствующие backend services |
| Пароли интеграций/закрытые credentials | Backend credential storage и master key |
| Права сотрудников и состав объектов | PostgreSQL, серверные access services |
| Личные UI preferences | Backend preference payload; browser cache вторичен |
| Выбор transport profile/API host | Канал/его проверенная runtime-конфигурация |

Секреты не являются полями для чтения в operator-facing settings API.
Значения master key и общих auth keys сохраняют между перезапусками;
их ротация — отдельная согласованная операция.

## Существенные настройки

`APP_RUNTIME_ROLE` выбирает `all/web/worker/bot-runner/db-migrate`.
`APP_DB_MODE=postgresql` обязателен для SQL runtime. В Compose используются
RabbitMQ, Redis coordination/fanout и S3 object mode.
Флаги `APP_MULTIBUSINESS_*` включаются явно; они не выводятся из наличия данных.

Пулы panel/child имеют отдельный бюджет. Child получает ограниченный контракт
запуска, поэтому переменной в родительском `.env` недостаточно, если она не
передана supervisor в child environment/конфигурацию.
Время JDBC-соединения не является сроком жизни диалога или пользовательской сессии.

## Изменение и проверка

Меняйте настройку через владеющий UI/API либо штатный конфигурационный файл.
После изменения проверьте права, сохранение, чтение после reload и нужный
сервис. Если изменено только отображение, не перезапускайте все роли автоматически.
Не меняйте master key ради устранения ошибки расшифровки без плана восстановления.

[Переменные окружения](environment_variables.md) · [UI preferences](UI_PREFERENCES_OWNERSHIP.md)
· [shared config](runbooks/shared-config-runtime-storage.md)
· [ротация credentials](runbooks/persisted-credential-rotation-apply.md).
