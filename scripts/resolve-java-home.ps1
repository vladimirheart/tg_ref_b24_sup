[CmdletBinding()]
param()

$ErrorActionPreference = 'Stop'
$candidates = New-Object System.Collections.Generic.List[string]
foreach ($configured in @($env:JAVA_HOME_25, [Environment]::GetEnvironmentVariable('JAVA_HOME_25', 'User'), $env:JAVA_HOME)) {
    if (-not [string]::IsNullOrWhiteSpace($configured)) { $candidates.Add($configured) }
}
foreach ($directory in @((Join-Path $env:USERPROFILE '.jdks'), (Join-Path $env:ProgramFiles 'Eclipse Adoptium'), (Join-Path $env:ProgramFiles 'Microsoft'))) {
    if (Test-Path -LiteralPath $directory -PathType Container) {
        Get-ChildItem -LiteralPath $directory -Directory -Filter 'jdk-25*' -ErrorAction SilentlyContinue |
            Sort-Object Name -Descending | ForEach-Object { $candidates.Add($_.FullName) }
    }
}
$javaCommand = Get-Command java.exe -ErrorAction SilentlyContinue
if ($javaCommand) { $candidates.Add((Split-Path (Split-Path $javaCommand.Source -Parent) -Parent)) }
foreach ($candidate in ($candidates | Select-Object -Unique)) {
    $java = Join-Path $candidate 'bin\java.exe'
    $javac = Join-Path $candidate 'bin\javac.exe'
    if (-not (Test-Path -LiteralPath $java) -or -not (Test-Path -LiteralPath $javac)) { continue }
    # java -version writes to stderr even on success. Capture it as process
    # output so Windows PowerShell 5.1 does not turn it into a terminating error.
    $startInfo = New-Object System.Diagnostics.ProcessStartInfo
    $startInfo.FileName = $java
    $startInfo.Arguments = '-version'
    $startInfo.UseShellExecute = $false
    $startInfo.CreateNoWindow = $true
    $startInfo.RedirectStandardOutput = $true
    $startInfo.RedirectStandardError = $true
    $process = New-Object System.Diagnostics.Process
    $process.StartInfo = $startInfo
    try {
        [void]$process.Start()
        $stdout = $process.StandardOutput.ReadToEndAsync()
        $stderr = $process.StandardError.ReadToEndAsync()
        if (-not $process.WaitForExit(15000)) { $process.Kill(); continue }
        $output = $stdout.GetAwaiter().GetResult() + $stderr.GetAwaiter().GetResult()
        $exitCode = $process.ExitCode
    } finally { $process.Dispose() }
    if ($exitCode -eq 0 -and ($output -match 'version\s+"(?<major>\d+)') -and [int]$Matches['major'] -ge 25) {
        [System.IO.Path]::GetFullPath($candidate)
        exit 0
    }
}
Write-Error 'JDK 25 or newer is required. Install Temurin 25 and set JAVA_HOME_25 or JAVA_HOME to its installation directory.'
exit 1
