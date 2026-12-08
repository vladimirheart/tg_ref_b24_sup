# Запуск на Windows

Актуально на 08.12.2026. Команды ниже выполняются в PowerShell из корня репозитория.

## Требования

Для локальной JVM нужны JDK 25, Git и Docker/Compose для PostgreSQL/RabbitMQ.
Maven Wrapper поставляется с проектом; отдельная старая установка Maven не
заменяет закреплённый wrapper. Для готового Docker runtime host JDK не нужен.

```powershell
java -version
docker version
docker compose version
```

Выберите JDK 25 через `JAVA_HOME_25` либо `JAVA_HOME` согласно launcher.
Сохраняйте другую установленную Java для rollback старых JAR, если она нужна.

## Новый локальный запуск

```powershell
.\scripts\bootstrap-first-run.ps1 -ValidateOnly
.\spring-panel\run-windows.bat
```

First-run создаёт отсутствующее окружение и обязательную инфраструктуру.
Дождитесь readiness и посмотрите фактический порт в startup log. Обычный адрес —
`http://127.0.0.1:8080/`. Если порт занят, используйте выбранный launcher порт
либо задайте `APP_HTTP_PORT` до запуска. SQLite fallback не создаётся.

## Контейнерный запуск

```powershell
.\scripts\docker-production-up.ps1 -ValidateOnly
.\scripts\docker-production-up.ps1 -Build
```

Подготовьте `.env`, secrets, shared config и persistent directories заранее.
Для edge/observability/backup есть отдельные параметры helper и overlays.
Docker Desktop/WSL должен иметь доступ к выбранным host-каталогам.

## Сборка

```powershell
.\spring-panel\mvnw.cmd -f spring-panel/pom.xml package
.\java-bot\mvnw.cmd -f java-bot/pom.xml package
```

Прямой JAR запуск требует того же поддерживаемого environment и данных;
наличие `target/panel-0.0.1-SNAPSHOT.jar` само по себе их не готовит.
Примеры путей хранилища используйте без привязки к профилю разработчика,
например `D:/IguanaData/attachments`. Фактические переменные:
[окружение](environment_variables.md), [пути](database-paths.md).

## Обновление и перенос

Не используйте bootstrap Force/удаление volumes для обновления рабочей установки.
Сохраните PostgreSQL, объекты, локальные файлы, external shared config и ключи.
Порядок: [перенос Windows](IGUANA_TRANSFER_WINDOWS.md),
[Java 25 upgrade](java25-upgrade.md), [production release](runbooks/production-launch-checklist.md).

Linux entrypoint локальной панели — `spring-panel/run-linux.sh`;
его параметры не следует переносить в PowerShell без проверки синтаксиса.
