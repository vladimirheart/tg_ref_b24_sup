# Перенос classpath тестового процесса в Java argument file

Промты пользователя:

- «делай пункты 1-4».
- «твоя работа остановилась из-за отсутствия токенов. токены доступны -  продолжи с места остановки».

Полный verified-full-v2 остановлен на 317 наборах: 5 640 тестов, 0 failures,
6 errors, 0 skipped. Единственный завершённый набор с ошибками —
BotProcessServiceTest: CreateProcess error=206 при старте Java с длинным classpath.
Это частичный RED, не результат полной проверки. XML и лог сохранены вне repo.

В BotProcessServiceTest classpath передаётся через UTF-8 argument file в TempDir,
с экранированием обратных слешей и кавычек. Сценарии probe и assertions не
изменены. Файл очищается жизненным циклом временного каталога JUnit.

Для остановки проверена точная identity Surefire JVM и цепочка родителей до
Maven из изолированного checkout и собственного verified-full-v2 runner.
Первый консервативный guard отказал, не выполнив остановку; после проверки
реального surefirebooter и всей цепочки остановлен только собственный test JVM.
Рабочие процессы панели и ботов не изменены.

Fresh fetch подтвердил HEAD и origin/main
08bdaadc9dd2036999267d699edd7512b19c59a4, main чистый.
Targeted GREEN и новый полный выпуск ещё проверяются.
Staging/commit/push, production migration/deploy не выполнялись.
