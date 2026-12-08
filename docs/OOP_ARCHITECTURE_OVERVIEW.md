# Архитектурные границы кода

Актуально на 08.12.2026. Обзор описывает рабочие зависимости, не нормативное
требование делить каждый большой файл на классы одинакового размера.

## Backend

Controllers принимают HTTP/session/CSRF inputs и делегируют доменные операции.
Services владеют бизнес-инвариантами, транзакциями и проверками текущего scope.
Repositories/JDBC реализуют persistence в PostgreSQL. Read models и DTO не
должны подменять авторизацию самим фактом наличия строки в интерфейсе.

Система сочетает JPA и JDBC. При совместной записи нужно учитывать flush,
текущую транзакцию и блокировки; новый независимый transaction boundary не
является универсальным способом «разблокировать» операцию.
Пример: [автозакрытие и follow-up](architecture/transaction-boundaries.md).

## Транспорт

`bot-core` определяет общие contracts; `bot-telegram`, `bot-vk`, `bot-max`
реализуют платформенные операции. `OutboundMessenger` и его реализации
выбираются transport-сервисом через DI, а не условной логикой страницы UI.
Backend задаёт canonical ownership и проверяет scoped principals/events повторно.
Подробнее: [контракт runtime](BOT_RUNTIME_CONTRACT.md).

## Доступ

Проверки current account/identity, business scope и shared-work membership
принадлежат серверным access services. Username/ФИО/видимый label не заменяют
numeric identity. OWNER/EDITOR/VIEWER и системные полномочия различаются.
Изменение только клиентского `can_edit` не выдаёт WRITE.
Подробнее: [модель доступа](access-control.md).

## Интерфейс

Thymeleaf собирает страницы и общие fragments. Browser entrypoints владеют
своим lifecycle/state; специализированные runtime получают явный host context,
а не копию изменяемого состояния. Общие EmployeeProfiles/Picker, tooltip,
ошибки и request feedback переиспользуются страницами.

SCSS entrypoints — композиция модулей. Для общих controls есть единый владелец,
локальное исправление не добавляет новый глобальный override. Compiled CSS
меняется вместе с SCSS; vendor/SRI assets не пересобираются случайно.
[Source layout](SOURCE_LAYOUT_POLICY.md), [модули настроек](architecture/settings-modules.md).

## Фоновые эффекты

Runtime role выбирается явно. Shared side effects защищаются lease/claim/
идемпотентностью либо остаются singleton. Межпроцессные UI events идут через
Redis, бизнес-намерения/квитанции — через durable storage.
Provider send, положительная receipt и commit локального эффекта — разные этапы.
[Роли](runtime-deployment-roles.md), [интеграции](integration-contract-hardening.md).

## Изменение кода

Сначала определите владельца инварианта и существующий публичный контракт.
Сохраняйте identity/scope, повторяемость, rollback и прежние внешние entrypoints
либо делайте совместимость явной. Размер файла — повод review, не самостоятельная
цель рефакторинга. Проверяйте соответствующий HTTP/SQL/browser contract и
не смешивайте успешную сборку с приёмкой реальной внешней доставки.
