param(
    [Parameter(Mandatory = $true)][string]$Archive,
    [Parameter(Mandatory = $true)][string]$Destination,
    [Parameter(Mandatory = $true)][string]$MavenVersion
)
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.IO.Compression.FileSystem
$root = [System.IO.Path]::GetFullPath((Join-Path $Destination ("apache-maven-" + $MavenVersion)))
$prefix = $root.TrimEnd('\', '/') + [System.IO.Path]::DirectorySeparatorChar
$zip = [System.IO.Compression.ZipFile]::OpenRead($Archive)
try {
    foreach ($entry in $zip.Entries) {
        $target = [System.IO.Path]::GetFullPath((Join-Path $Destination $entry.FullName))
        if (-not $target.Equals($root, [System.StringComparison]::OrdinalIgnoreCase) -and
            -not $target.StartsWith($prefix, [System.StringComparison]::OrdinalIgnoreCase)) {
            throw 'Maven archive entry escapes the expected installation directory.'
        }
        if ([string]::IsNullOrEmpty($entry.Name)) {
            [void][System.IO.Directory]::CreateDirectory($target)
        } else {
            [void][System.IO.Directory]::CreateDirectory([System.IO.Path]::GetDirectoryName($target))
            [System.IO.Compression.ZipFileExtensions]::ExtractToFile($entry, $target, $true)
        }
    }
} finally { $zip.Dispose() }
