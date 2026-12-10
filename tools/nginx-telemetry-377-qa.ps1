param([string]$Image = 'nginx:1.30.7-alpine')
$ErrorActionPreference = 'Stop'
$taskRoot = Split-Path $PSScriptRoot -Parent
$taskDirectory = [System.IO.Path]::GetFullPath((Join-Path $taskRoot 'spring-panel/target/nginx-telemetry-377'))
[System.IO.Directory]::CreateDirectory($taskDirectory) | Out-Null
$taskFile = Join-Path $taskDirectory 'default.conf'
$source = [System.IO.File]::ReadAllText((Join-Path $taskRoot 'docker/nginx/panel-direct.conf'))
$needle = 'server panel-web:8080 resolve;'
if (($source.Split(@($needle), [System.StringSplitOptions]::None)).Count -ne 2) { throw 'Unexpected upstream configuration.' }
$source = $source.Replace($needle, 'server 127.0.0.1:8080;')
$source += "`nserver { listen 8080; location / { return 200 'private-upstream-ok'; } }`n"
[System.IO.File]::WriteAllText($taskFile, $source, [System.Text.UTF8Encoding]::new($false))
$taskContainer = 'iguana-audit377-' + [guid]::NewGuid().ToString('N')
$started = $false
try {
    & docker run --rm --detach --name $taskContainer --label 'iguana.audit=377' --publish '127.0.0.1::80' --mount "type=bind,source=$taskFile,target=/etc/nginx/conf.d/default.conf,readonly" $Image | Out-Null
    if ($LASTEXITCODE -ne 0) { throw 'Failed to start isolated nginx.' }
    $started = $true
    $mapping = @(& docker port $taskContainer '80/tcp')
    if ($LASTEXITCODE -ne 0 -or $mapping.Count -ne 1) { throw 'Unexpected disposable port.' }
    $portMatch = [regex]::Match($mapping[0], '^127\.0\.0\.1:([0-9]+)$')
    if (-not $portMatch.Success) { throw 'Unexpected disposable port.' }
    $address = 'http://127.0.0.1:' + $portMatch.Groups[1].Value
    Add-Type -AssemblyName System.Net.Http
    $handler = [System.Net.Http.HttpClientHandler]::new()
    $handler.UseProxy = $false
    $client = [System.Net.Http.HttpClient]::new($handler)
    $client.Timeout = [TimeSpan]::FromSeconds(2)
    $ready = $false
    for ($i=0; $i -lt 20; $i++) {
        $running = @(& docker inspect --format '{{.State.Running}}' $taskContainer)
        if ($LASTEXITCODE -ne 0 -or $running.Count -ne 1 -or $running[0] -ne 'true') { throw 'Disposable nginx exited before readiness.' }
        try { $response = $client.GetAsync($address + '/nginx-health').GetAwaiter().GetResult(); $ready = [int]$response.StatusCode -eq 200; $response.Dispose() } catch { }
        if ($ready) { break }; Start-Sleep -Milliseconds 100
    }
    if (-not $ready) { throw 'Isolated ingress did not become ready.' }
    & docker exec $taskContainer nginx -t
    if ($LASTEXITCODE -ne 0) { throw 'Invalid nginx configuration.' }
    foreach ($suffix in @('/actuator/prometheus','/actuator/prometheus/','/actuator/prometheus;ignored','/actuator/prometheus%3bignored','/actuator/info','/actuator/info/')) {
        $response = $client.GetAsync($address + $suffix).GetAwaiter().GetResult()
        $status = [int]$response.StatusCode; $response.Dispose()
        if ($status -ne 404) { throw "Public telemetry was not blocked: $suffix ($status)" }
    }
    foreach ($suffix in @('/clients','/actuator/health/readiness')) {
        $response = $client.GetAsync($address + $suffix).GetAwaiter().GetResult()
        if ([int]$response.StatusCode -ne 200 -or $response.Content.ReadAsStringAsync().GetAwaiter().GetResult() -ne 'private-upstream-ok') { throw "Ingress regression: $suffix" }
        $response.Dispose()
    }
    $client.Dispose()
    $internal = @(& docker exec $taskContainer wget -qO- 'http://127.0.0.1:8080/actuator/prometheus')
    if ($LASTEXITCODE -ne 0 -or ($internal -join '') -ne 'private-upstream-ok') { throw 'Internal scrape changed.' }
    [System.IO.File]::WriteAllText((Join-Path $taskDirectory 'result.json'), '{"public_metrics":404,"internal_scrape":200,"readiness":200,"path_parameter_bypass":false}', [System.Text.UTF8Encoding]::new($false))
    Write-Host 'Isolated ingress: telemetry denied, readiness and internal scrape preserved.'
} finally {
    if ($started) {
        $labelJson = @(& docker inspect --format '{{json .Config.Labels}}' $taskContainer)
        $labels = ($labelJson -join "`n") | ConvertFrom-Json
        if ($LASTEXITCODE -eq 0 -and $labels.'iguana.audit' -eq '377' -and $taskContainer.StartsWith('iguana-audit377-')) {
            & docker stop --time 5 $taskContainer | Out-Null
        } else { throw 'Disposable container identity changed; refusing to stop it.' }
    }
}
