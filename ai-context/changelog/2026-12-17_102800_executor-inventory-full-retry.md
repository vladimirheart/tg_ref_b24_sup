# Явный inventory executor восстановления и повтор полного выпуска

Промт пользователя: «делай 1-3 пункты».
Разрешение обслуживания: «если требуется, то можешь остановить рабочие панель и ботов - их на текущий момент не использую».

Первый полный clean verify выявил одну failure:
RuntimeLifecycleBoundarySourceContractTest.manualExecutorInventoryIsExplicitAndCannotGrowSilently.
Новый BotProcessRecoveryService не был внесён в явный список executor.
Исправлен список с сохранением строгого containsExactlyInAnyOrder; добавлен
отдельный контракт BOT_RUNNER/PROCESS_LOCAL, single-thread/single-flight и shutdown.
Проверки не отключались, assertions не ослаблялись.

149 targeted runtime tests GREEN, включая 7 lifecycle boundary checks,
ошибок и skips нет. Product Java implementation после targeted46 не менялась.
Полный v1 RED сохранён с 233 промежуточными XML. Остановлено только подтверждённое
дочернее дерево неудачного build; автоматический finally восстановил точные
runner/web/worker/Grafana. Testcontainers Ryuk сам удалил свой session.
Неподтверждённое удаление не выполнялось: ownership guards остановили такой шаг.

Для clean verify v2 повторно приостановлены те же четыре контейнера по сохранённому
разрешению. DB/очереди/хранилище и сбор метрик/журналов сохраняются. Native1800s
запускается только после полного GREEN; restore остаётся обязательным finally.

Baseline b20cb2f9dbe59f088aa8b336447c447e04d62746; основной checkout неизменён,
source_applied=false, staged=false, committed=false, pushed=false, deployment=false.
Evidence: C:\1C\backup\audit-next-388-390-20261216.
