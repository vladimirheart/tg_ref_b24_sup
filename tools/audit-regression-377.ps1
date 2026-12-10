param([string]$MavenRepository = '')
$ErrorActionPreference = 'Stop'
$taskRoot = Split-Path $PSScriptRoot -Parent
$tests = 'ClientsServiceTest,ClientDirectoryQueryPostgresTest,ClientsControllerWebMvcTest,UiEventStreamFanoutTest,UiEventOutboxWatcherTest,RuntimeWorkerCheckpointPostgresTest,NotificationPushServiceTest,NotificationSnapshotReaderTest,JdbcPoolReleasePostgresTest,DialogAutoCloseTransactionPostgresTest,SharedWorkMainHttpPostgresTest'
Push-Location (Join-Path $taskRoot 'spring-panel')
try {
    $arguments = @('-q', ('-Dtest=' + $tests))
    if ($MavenRepository) { $arguments += ('-Dmaven.repo.local=' + $MavenRepository) }
    $arguments += 'test'
    & .\mvnw.cmd @arguments
    if ($LASTEXITCODE -ne 0) { throw 'Java/PostgreSQL audit regressions failed.' }
} finally { Pop-Location }
& node (Join-Path $PSScriptRoot 'audit-regression-377.cjs')
if ($LASTEXITCODE -ne 0) { throw 'Analytics concurrency regressions failed.' }
& (Join-Path $PSScriptRoot 'nginx-telemetry-377-qa.ps1')
Write-Host 'Audit regression gate passed. Full-panel capacity and external messenger delivery require separate acceptance.'
