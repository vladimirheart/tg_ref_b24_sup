param(
    [Parameter(Mandatory = $true)][string]$Archive,
    [Parameter(Mandatory = $true)][string]$ExpectedSha512
)
$ErrorActionPreference = 'Stop'
if (-not [System.IO.File]::Exists($Archive)) { throw 'Maven archive is missing.' }
$stream = [System.IO.File]::OpenRead($Archive)
$algorithm = [System.Security.Cryptography.SHA512]::Create()
try {
    $actual = ([System.BitConverter]::ToString($algorithm.ComputeHash($stream))).Replace('-', '').ToLowerInvariant()
    if ($actual -ne $ExpectedSha512.ToLowerInvariant()) { throw 'Maven archive checksum mismatch.' }
} finally {
    $stream.Dispose()
    $algorithm.Dispose()
}
