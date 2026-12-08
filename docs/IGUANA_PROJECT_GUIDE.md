# Установка и сопровождение Iguana

Актуально на 08.12.2026. Команды выполняются из корня репозитория, если не указано иное.

## Подготовка

Для локальной сборки нужны JDK 25, Git, Maven Wrapper из репозитория и Docker
для инфраструктуры/интеграционных тестов. Для запуска готового Docker image
host JDK не нужен. Сеть должна разрешать зависимости сборки и выбранные API провайдеров.

Различайте новую установку и обновление работающей. Новая получает отдельные
данные/ключи; рабочая сохраняет PostgreSQL, object storage, вложения, shared config
и ключ шифрования. Получение исходников не заменяет восстановление этих данных.

## Новая локальная установка

```powershell
.\scripts\bootstrap-first-run.ps1 -ValidateOnly
.\spring-panel\run-windows.bat
```

Bootstrap при первом запуске создаёт отсутствующее окружение, каталоги и
локальные PostgreSQL/RabbitMQ. `-SkipDocker` не создаёт SQL fallback: нужная
инфраструктура в таком режиме должна быть подготовлена заранее. `-Force`
не используется как обычная команда обновления существующей установки.
Проверьте фактический адрес в startup log; обычный порт панели 8080.

## Полный Docker-контур

1. Подготовьте `.env` на основе требуемого сценария и реальные ключи.
2. Укажите внешние shared config, attachments и logs directories.
3. Проверьте конфигурацию helper-скриптом.
4. Соберите и запустите контур.

```powershell
.\scripts\docker-production-up.ps1 -ValidateOnly
.\scripts\docker-production-up.ps1 -Build
```

Bash entrypoint: `./scripts/docker-production-up.sh`.
Публичный ingress подключается `-Edge`, observability — `-Observability`,
backup services — `-Backup`. Полные параметры: [Docker-контур](docker-production-contour.md).
Placeholder secrets допускаются только в намеренно изолированном тесте;
штатный production preflight их отклоняет.

## Проверка запуска

```powershell
docker compose -f docker-compose.production-contour.yml ps
docker compose -f docker-compose.production-contour.yml logs --tail 100 panel-web ops-worker bot-runner
Invoke-WebRequest http://127.0.0.1:8080/actuator/health/readiness
```

Используйте фактический набор `-f` overrides вашей установки. `db-migrate`
должен завершиться успешно; долгоживущие роли должны быть healthy.
После входа проверьте доступные страницы и сохранность сессии.
Сначала создайте канал/анкету в UI, затем разрешите запуск нужного бота.

## Обновление

Согласуйте source revision, image/JAR каждой изменяемой роли и rollback pointer.
Проверьте pending Flyway migrations, backup/restore и набор изменений. Собирайте
артефакты отдельно от рабочей БД. Обновляйте только нужные роли; изменение
интерфейса не требует автоматического перезапуска всех ботов.

[Порядок выпуска](runbooks/production-launch-checklist.md),
[Java 25 upgrade](java25-upgrade.md), [перенос Windows](IGUANA_TRANSFER_WINDOWS.md),
[backup/restore](runbooks/production-backup-recovery.md).

## Разработка

```powershell
.\spring-panel\mvnw.cmd -f spring-panel/pom.xml test
.\java-bot\mvnw.cmd -f java-bot/pom.xml test
```

Часть тестов поднимает изолированную PostgreSQL/другую инфраструктуру через
Testcontainers. Не направляйте их на рабочие сервисы. В `tools/` находятся
browser fixtures и проверки интерфейса. SCSS и compiled CSS меняются вместе;
изменённые assets получают cache revision в шаблонах.

Взаимодействие UI/прав/ботов: [оператор](operator-guide.md), [права](access-control.md),
[runtime contract](BOT_RUNTIME_CONTRACT.md), [source layout](SOURCE_LAYOUT_POLICY.md).
