@ECHO OFF
SETLOCAL
CHCP 65001 >NUL 2>&1

REM Direct mvnw.cmd calls must use the same UTF-8 contract as run-windows.bat.
SET "UTF8_MAVEN_OPTS=-Dfile.encoding=UTF-8 -Dsun.jnu.encoding=UTF-8 -Dsun.stdout.encoding=UTF-8 -Dsun.stderr.encoding=UTF-8"
IF DEFINED MAVEN_OPTS (
  SET "MAVEN_OPTS=%UTF8_MAVEN_OPTS% %MAVEN_OPTS%"
) ELSE (
  SET "MAVEN_OPTS=%UTF8_MAVEN_OPTS%"
)

SET MAVEN_VERSION=3.9.16
SET BASE_DIR=%~dp0
SET "RESOLVED_JAVA_HOME="
FOR /F "usebackq delims=" %%J IN (`powershell.exe -NoLogo -NoProfile -ExecutionPolicy Bypass -File "%BASE_DIR%..\scripts\resolve-java-home.ps1"`) DO SET "RESOLVED_JAVA_HOME=%%J"
IF NOT DEFINED RESOLVED_JAVA_HOME EXIT /B 1
SET "JAVA_HOME=%RESOLVED_JAVA_HOME%"
SET "PATH=%JAVA_HOME%\bin;%PATH%"
SET WRAPPER_DIR=%BASE_DIR%.mvn
SET MAVEN_DIR=%WRAPPER_DIR%\apache-maven-%MAVEN_VERSION%
SET MAVEN_CMD=%MAVEN_DIR%\bin\mvn.cmd
SET ARCHIVE=%WRAPPER_DIR%\apache-maven-%MAVEN_VERSION%-bin.zip
SET DOWNLOAD_URL=https://repo.maven.apache.org/maven2/org/apache/maven/apache-maven/%MAVEN_VERSION%/apache-maven-%MAVEN_VERSION%-bin.zip

IF EXIST "%MAVEN_CMD%" GOTO run_maven

IF NOT EXIST "%WRAPPER_DIR%" (
  MKDIR "%WRAPPER_DIR%"
)

IF NOT EXIST "%ARCHIVE%" (
  POWERSHELL -NoProfile -ExecutionPolicy Bypass -Command "Write-Host 'Downloading Maven %MAVEN_VERSION%...'; Invoke-WebRequest -Uri '%DOWNLOAD_URL%' -OutFile '%ARCHIVE%'"
)

IF NOT EXIST "%ARCHIVE%" GOTO fallback_mvn

POWERSHELL -NoProfile -ExecutionPolicy Bypass -File "%BASE_DIR%..\scripts\verify-maven-archive.ps1" -Archive "%ARCHIVE%" -ExpectedSha512 ed41650d42485cfc243fad22158caf9cbb5dc408ce7a09ddb94dd42a019de929ca43065bfa450612cf12bf78b5cafa3884b96c090de326ff590448c933454af3
IF ERRORLEVEL 1 EXIT /B 1

POWERSHELL -NoProfile -ExecutionPolicy Bypass -File "%BASE_DIR%..\scripts\extract-maven-archive.ps1" -Archive "%ARCHIVE%" -Destination "%WRAPPER_DIR%" -MavenVersion "%MAVEN_VERSION%"
IF ERRORLEVEL 1 EXIT /B 1

:run_maven
IF EXIST "%MAVEN_CMD%" (
  "%MAVEN_CMD%" %*
) ELSE (
  GOTO fallback_mvn
)

:fallback_mvn
WHERE mvn >NUL 2>&1
IF %ERRORLEVEL% EQU 0 (
  ECHO Maven wrapper could not be prepared. Falling back to 'mvn' on PATH...>&2
  mvn %*
) ELSE (
  ECHO Maven wrapper could not be prepared and 'mvn' was not found on PATH.>&2
  EXIT /B 1
)
