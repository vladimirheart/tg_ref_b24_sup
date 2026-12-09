# Визуальные справочники и метки бизнеса —01-356

Промт пользователя:

> в настройках, статусы клиентов. не отображается цвет, пока не откроешь на редактирование; не работает счётчик; при редактировании цвет сверху названия поля; "Редактировать" и "Сохранить" превратить в иконки а описание положить под тултип (в целом по проекту подобные кнопки должны быть иконками, чтобы не развивать шумность страницы), и держать статично в хэдере окна, справа от "
>
> ###### Статусы клиентов
>
> Названия и цветовая семантика статусов клиентов."
>
> тут-же, настрока "метки бизнесов" как будто не тянет настройку на страницу списка диалогов и окна диалогов. и разметка плавает. проверь как и ранее W3C. и в целом разметка в проекте должна соответствовать стандартам. важно не раздувать js и css файлы


## Изменения

- В appearance bootstrap добавлен statusUsage: один aggregate текущих клиентов
  с обращениями, как /clients, без количества исторических обращений/N+1.
  Запрос только с appearance permission. Подтверждён PostgreSQL regression.
- Добавлены недостающие preview/main styles; цвет до edit, picker и имя на одной
  строке, доступные подписи полей. Icon-only edit/save/cancel статично справа
  в sticky header; busy/error/cancel и общий tooltip. Business add/save тоже
  перенесены в header, поля выровнены и связаны с label.
- BusinessBadgeRuntime объединяет initial/fetched list/header: HEX/icon validation,
  безопасные DOM nodes, CSS variables/reset и мини-иконка в карточке. Из hosts
  удалена дублирующая реализация. Убрано hover правило, стиравшее настройку.
- Escape при видимом tooltip скрывает его, сохраняя modal; следующее Escape
  продолжает обычное закрытие. Изменены соответствующие cache keys.
- SCSS/generatedCSS согласованы, локальный catalog partial; project docs и
  UI ownership/accessibility rule обновлены. Нет общего нового override.

## Проверки

122 targeted Java/MVC/PostgreSQL,9Node,8browser Edge/Chromium ×light/dark ×1440/320
и32shared-style comparisons GREEN. Реальный ThymeleafHTML/production assets.
Save/reload/cancel/error draft, current-client count/filter, цвет/геометрия
picker/header/sticky, focus/Escape/reflow, business fetch/header/icon/reset/hover.
Browser RED выявил Escape propagation; исправление проверено повторно без
ослабления assertions. Source operator v1 остановился на синтаксической опечатке
до записи checkout; исправленный v2 выполнен послеGREEN.

Ни реальных сообщений, ни пользовательских настроек QA не меняет; fixtures
только на loopback, PostgreSQL изолированная с nonce/ownership guards.
EXPLAIN ANALYZE рабочего агрегата0.133ms execution в текущем срезе.
W3C WAI buttons/labels/tooltip/reflow сверены по первичным источникам; это
проверка изменённых блоков и правило дальнейших изменений, не сертификация UI.

Baseline HEAD/origin:`107ac7cf817d0a61d7689653f17e489b5b00741f`.
Image:`sha256:4ae5f235edcf99d66ebf29de2ee144a0024a6622e889cb96aa2fd180eef0c71e` (`iguana-panel:appearance-356-107ac7cf-20261209`).
Web:`c30f7f4463ef48b6f1f6088f127027f563506091614688bc5d6d288d1042eb14`.
Поменяны2Java owner classes/nested classes и16resources; прочиеJARentries
и библиотеки сохранены побайтно. Толькоweb rollout; runner/worker/infra прежние.
ENV/mounts/pools и schema113fingerprint совпали до/после; DBmigration/backfill нет.
HTTP/login/readiness200,7staticresources bytes exact.
Rollback354image/override сохранены, реальный откат не выполнялся.

source_applied=true; deployment=true; db_migration=false; staged=false;
committed=false; pushed=false; acceptance=false.

Evidence/source/QA/rollback и manual Git helper:`C:\1C\backup\deploy-feedback-4ca73f33b-20261119\autoclose-5709623-r339-20261203\appearance-356-20261209`.
