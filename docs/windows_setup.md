# Windows launch guide for the Spring panel

This guide describes how to run the Spring Boot replacement for the support panel on Windows 10/11 without relying on WSL.

> ℹ️  Instructions for setting `.env` and environment variables on Windows and Linux are collected in [docs/environment_variables.md](environment_variables.md).

For an existing installation on another machine, follow [the Java 25 upgrade procedure](java25-upgrade.md) before updating the checkout.

## 1. Install prerequisites
1. Download and install [Eclipse Temurin 25 LTS](https://adoptium.net/temurin/releases/?version=25). During installation enable the option to set `JAVA_HOME`.
2. (Optional) If you already have Maven installed globally you can keep using it. Otherwise the repository now ships with cross-platform Maven Wrapper scripts that will download Maven 3.9.16 on first run.
3. Docker Desktop can now be installed automatically by the first-run bootstrap via `winget`, so you do not have to install it manually in advance on a clean Windows machine.

> ℹ️  If you already use a JDK manager (SDKMAN!, IntelliJ, etc.) simply ensure `java -version` prints 25.x or newer. The helper scripts prefer the local `mvnw`/`mvnw.cmd` and fall back to a global Maven installation if present.

## 2. Clone the repository
```powershell
PS> git clone https://example.com/tg_ref_b24_sup.git
PS> cd tg_ref_b24_sup\spring-panel
```

## 3. Start the application
The repository ships with a helper script that works in *cmd.exe* and PowerShell. It checks for JDK 25, prefers the bundled Maven Wrapper and falls back to a global Maven installation if present:
```powershell
PS> .\run-windows.bat
```

On a fresh clone the script now runs a first-run bootstrap automatically when the repository root does not yet contain `.env`:

- creates `.env`;
- prepares `attachments`, `logs` and `bot_databases`;
- if Docker Desktop is missing, tries to install it automatically via `winget`;
- starts Docker Desktop and waits until `docker info` becomes ready;
- starts local PostgreSQL and RabbitMQ through `docker compose`;
- if Docker/required PostgreSQL-first infrastructure still cannot be used after the install attempt, bootstrap exits with an error instead of falling back to business SQLite.

If you want to disable the automatic Docker Desktop installation and keep the old behavior, set:

```powershell
$env:IGUANA_BOOTSTRAP_INSTALL_DOCKER = "false"
.\run-windows.bat
```

If you want to rerun the same setup manually, use:

```powershell
PS> ..\scripts\bootstrap-first-run.ps1 -Force
```

The script now bundles the Maven Wrapper (`mvnw.cmd`), so Maven will be downloaded automatically on the first run. If you have Maven installed globally it will be used as a fallback.

After the dependencies download the panel becomes available at <http://localhost:8080/>. There is no supported `admin/admin` bootstrap fallback; if no administrator exists, configure `APP_SECURITY_BOOTSTRAP_ADMIN_USERNAME` and `APP_SECURITY_BOOTSTRAP_ADMIN_PASSWORD` explicitly.

If another service already listens on port 8080, set `APP_HTTP_PORT` before launching to override the HTTP port without editing `application.yml`:

```powershell
$env:APP_HTTP_PORT = "9090"
./run-windows.bat
```

### JVM and application arguments

To tune the JVM or pass extra Spring Boot arguments export `JAVA_OPTS` and `SPRING_OPTS` before launching:

```powershell
$env:JAVA_OPTS = "-Xmx1024m -Duser.timezone=UTC"
$env:SPRING_OPTS = "--server.port=9090 --spring.profiles.active=prod"
./run-windows.bat --debug
```

Both variables are optional; any additional command-line arguments are forwarded to `mvn spring-boot:run`.

## 4. Storage directories on NTFS
Uploaded files are stored under the working directory:

```
attachments
├── knowledge_base
└── avatars
```

If you prefer a different location on Windows (for example `D:\PanelData`), either update `application.yml` or set environment variables before starting the panel:

```powershell
$env:APP_STORAGE_ATTACHMENTS = "D:/PanelData"
$env:APP_STORAGE_KNOWLEDGE_BASE = "D:/PanelData/knowledge_base"
$env:APP_STORAGE_AVATARS = "D:/PanelData/avatars"
./run-windows.bat
```

The Spring Boot relaxed binding automatically maps these variables to `app.storage.*`. Backslashes must be escaped when defined via JVM system properties (e.g. `-Dapp.storage.attachments=C:\\PanelData`).

## 5. Useful commands
- Rebuild JAR: `mvnw.cmd package` (or `mvn package` if Maven is installed globally)
- Run from the compiled JAR: `java -jar target/panel-0.0.1-SNAPSHOT.jar`

The application has been verified to create and normalize directories via `java.nio.file.Path`, so the same code paths work on both Windows and Linux.

## 6. Quick start on Linux

Linux users can reuse the same workflow without installing WSL:

```bash
cd spring-panel
chmod +x run-linux.sh   # once after cloning
export JAVA_OPTS="-Xmx1024m"
export SPRING_OPTS="--server.port=9090"
./run-linux.sh --debug
```

The script validates that Java 25 is present, uses the Maven Wrapper if available and exits cleanly on `Ctrl+C`. Storage directories can be overridden with the same `APP_STORAGE_*` variables as on Windows.
