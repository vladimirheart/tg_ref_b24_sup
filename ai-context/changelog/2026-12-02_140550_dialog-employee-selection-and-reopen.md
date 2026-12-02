# 01-334 — Выбор сотрудников, передача и переоткрытие диалога

Дата: 02.12.2026 14:05 МСК.

Пользовательский промт (дословно):

```text
- Участник не выбирается и не добавляется в новый активный чат
- Аналогично и с передачей диалога, участник ищется, но не выбирается, перевести диалог нельзя. да и поле отображения сотрудников маленькое и неочевидно требование для скролла.
- при попытке переоткрыть диалог, возвращает "диалог не найден"
```

Приложены два скриншота BUSINESS-диалога.

Исправлена потеря выбора сотрудника при background page/profile refresh.
Общий employee picker сохраняет DOM/focus при неизменных options и проверяет
актуальность native значения перед выбором. Обновление того же диалога сохраняет
допустимый выбор; другой диалог сбрасывает его. Списки в обоих модальных окнах
увеличены и получили подсказку фактической прокрутки; передача открывается шире.
На низком окне раскрытие прокручивает body к поиску и первым сотрудникам,
сохраняя доступные действия в footer; закрытие возвращает к выбранному полю.

BUSINESS передача подключена к существующему scoped assignment workflow с
полной owner identity, Authentication, revision и строковыми candidate IDs.
Сохранены CSRF/права/CAS; нет global/legacy fallback, повторного POST при 409
и записи устаревших результатов в другую карточку. BUSINESS переоткрытие
подключено к scoped work workflow, сохраняющему категории, историю и предыдущий
счётчик переоткрытий. Конфликт возвращает 409. После refresh кнопки используют
новый статус строки. GENERAL/legacy guards и маршруты не ослаблялись.

Node 223/223 (baseline 212/212); 490 уникальных targeted Java cases GREEN,
skipped=0. В первом PostgreSQL run ошибся новый тест: fixture reopen_count=7,
поэтому после reopen правильно 8. Новая проверка исправлена на previousCount+1;
все 8 затронутых PostgreSQL cases повторно GREEN. Старые проверки не ослаблены,
исходный RED сохранён; case-level summary в ignored target.
Actual-template browser: 12 viewport/theme scenarios + 5 picker cases GREEN.
Отдельно воспроизведён baseline RED удаления option между pointerdown и click.
Sass/compile/package GREEN; JAR проходит byte comparison с ресурсами/classes.
Полный Java suite и ручная проверка пользовательской production не выполнялись.

Baseline HEAD/origin/main: 02fab48285364afc74b48931c4b156a8ceb7d464.
Валидация в detached sandbox; перенос 22 файлов только через content/blob и
exact-scope guards. Task status 🟣: AI завершил, пользователь ещё не принял.
Подробные результаты и факт source_applied — target/dialog-actions-334-apply.json.
Stage/commit/push/deploy/migrations не выполняются; production на другой машине.
PostgreSQL проверки использовали только одноразовый loopback cluster с nonce.
