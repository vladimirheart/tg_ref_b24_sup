# Iguana

![Iguana](spring-panel/src/main/resources/static/iguana-icon.svg)

Iguana — операторская панель поддержки с каналами Telegram, VK и MAX.
Она объединяет обращения, анкеты, переписку и файлы, клиентов, задачи и проекты,
инциденты, базу знаний, AI Ops, отчёты и управление ботами.

Документация сверена с исходниками **8 декабря 2026 года**.
Полный каталог: [docs/README.md](docs/README.md).

## С чего начать

| Задача | Документ |
| --- | --- |
| Понять устройство системы | [Обзор проекта](docs/CURRENT_PROJECT_DOCUMENTATION.md) |
| Работать в панели | [Руководство оператора](docs/operator-guide.md) |
| Настроить права | [Модель доступа](docs/access-control.md) |
| Подготовить окружение | [Руководство по установке](docs/IGUANA_PROJECT_GUIDE.md) |
| Запустить контейнеры | [Docker-контур](docs/docker-production-contour.md) |
| Настроить переменные и секреты | [Конфигурация](docs/configuration.md), [переменные](docs/environment_variables.md) |
| Обновить рабочую установку | [Порядок выпуска](docs/runbooks/production-launch-checklist.md) |
| Восстановить данные | [Резервирование и восстановление](docs/runbooks/production-backup-recovery.md) |
| Разобрать доставку сообщений | [Контракт ботов](docs/BOT_RUNTIME_CONTRACT.md), [ошибки файлов](docs/runbooks/message-upload-errors.md) |

## Состав

| Компонент | Ответственность |
| --- | --- |
| `spring-panel/` | Spring Boot backend, Thymeleaf UI, права, доменные операции и внутренние API |
| `java-bot/bot-core/` | Общий runtime транспорта, анкеты и работа с контрактом backend |
| `java-bot/bot-telegram/`, `bot-vk/`, `bot-max/` | Адаптеры мессенджеров |
| PostgreSQL | Канонические бизнес-данные, сессии, задания, квитанции и история |
| RabbitMQ | Очереди интеграционного транспорта |
| Redis | Координация, временное состояние и доставка UI-событий между процессами |
| S3/MinIO и каталог вложений | Объекты и совместимость существующих файлов |
| Внешний shared config | Настройки и закрытые runtime-файлы установки |

Текущая сборка использует **Java 25**, **Spring Boot 4.2.0** и Maven Wrapper
**3.9.16**. Альтернативный SQL runtime вместо PostgreSQL не поддерживается.
Инфраструктурные образы и настройки зафиксированы в
[Compose](docker-compose.production-contour.yml); рабочие overrides проверяются отдельно.

## Новая локальная установка на Windows

Нужны JDK 25, Git и работающий Docker с Compose. Из корня репозитория:

```powershell
.\spring-panel\run-windows.bat
```

First-run bootstrap готовит окружение и локальные PostgreSQL/RabbitMQ. При
недоступной обязательной инфраструктуре запуск завершается ошибкой. Панель
обычно открывается на `http://127.0.0.1:8080/`; фактический порт выводится при запуске.
Для существующей установки используйте её сохранённые настройки и данные.

## Контейнерная установка

Сначала подготовить [проверенный bundle](docs/runbooks/verified-release.md).
После подготовки `.env`, ключей и каталогов:

```powershell
.\scripts\docker-production-up.ps1 -ValidateOnly
.\scripts\docker-production-up.ps1 -Build
```

Нормальный контур содержит `db-migrate`, `panel-web`, `ops-worker`, `bot-runner`
и инфраструктуру. `bot-runner` запускает отдельный дочерний процесс каждого
активного канала; не запускайте параллельно аварийные static bot services.
Для публичного ingress добавляется `-Edge`, для мониторинга — `-Observability`.
Настройки реплик и ограничения описаны в [Docker-контуре](docs/docker-production-contour.md).

## Сборка и проверки

```powershell
.\spring-panel\mvnw.cmd -f spring-panel/pom.xml package
.\java-bot\mvnw.cmd -f java-bot/pom.xml package
```

Интеграционные тесты используют отдельную инфраструктуру. Проверки интерфейса
находятся в `tools/`, тесты Java — в `src/test` модулей. Правила изменения SCSS,
JS и шаблонов: [SOURCE_LAYOUT_POLICY.md](docs/SOURCE_LAYOUT_POLICY.md).
Сборка, тестовые контуры и поддержка документации: [руководство разработчика](docs/development.md).
Последние пользовательские изменения: [release-notes.md](docs/release-notes.md).
