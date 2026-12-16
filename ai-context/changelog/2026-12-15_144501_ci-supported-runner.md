# Закреплена совместимая ОС CI

Время: 15.12.2026, около14:45МСК.

Промты пользователя: «делай пункты 1-4»; «4. не понял - раскрой задачу».

Области: .github/workflows/release-verify.yml, задача01-385/task-list.

- Проверен последний push2d6086e и неуспешный CI run49491081333.
- Причина: Playwright1.58.2 не поддерживает ubuntu26.04-x64, выбранную ubuntu-latest. До Java/browser/load tests pipeline не дошёл.
- Runs-on закреплён на ubuntu-24.04, подтверждённой source nativeDeps1.58.2 и GitHub runner-images. Порядок проверок, версии, timeout и permissions не ослаблены.
- Объяснены CI, отдельная merge-policy и граница deploy. Branch protection endpoint вернул403; политика/доступы не менялись.
- Remote публикация/повторный CI ещё не выполнялись; source правка находится в изолированном checkout.
