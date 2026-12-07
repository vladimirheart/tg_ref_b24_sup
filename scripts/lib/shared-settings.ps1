function Initialize-IguanaSharedSettings {
    param([Parameter(Mandatory = $true)][string]$RepoRoot)
    $target = Join-Path $RepoRoot 'config\shared\settings.json'
    if (Test-Path -LiteralPath $target -PathType Leaf) { return }
    $template = Join-Path $RepoRoot 'config\shared\settings.example.json'
    if (-not (Test-Path -LiteralPath $template -PathType Leaf)) {
        throw "Shared settings template is missing: $template"
    }
    # Do not overwrite credentials/settings if another bootstrap wins the race.
    try { [System.IO.File]::Copy($template, $target, $false) }
    catch [System.IO.IOException] {
        if (-not (Test-Path -LiteralPath $target -PathType Leaf)) { throw }
    }
}
