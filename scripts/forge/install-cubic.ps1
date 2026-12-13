# Run in the extracted archive. Select a NEW Forge 1.21.1 instance.
param([Parameter(Mandatory=$true)][string]$Instance)
$ErrorActionPreference = 'Stop'
$root = (Resolve-Path -LiteralPath $Instance).Path
$mods = Join-Path $root 'mods'
$config = Join-Path $root 'config/bettercubicchunks.json'
foreach ($path in @($config, (Join-Path $root 'saves'), (Join-Path $root 'server.properties'), (Join-Path $root 'world'))) {
    if ((Test-Path -LiteralPath $path -PathType Leaf) -or
        ((Test-Path -LiteralPath $path -PathType Container) -and (Get-ChildItem -Force -LiteralPath $path))) {
        throw "Select a fresh profile. Found $path"
    }
}
if ((Test-Path -LiteralPath $mods) -and (Get-ChildItem -Force -LiteralPath $mods)) {
    throw 'Select a fresh profile with an empty mods folder.'
}
foreach ($line in Get-Content -LiteralPath (Join-Path $PSScriptRoot 'checksums.sha256')) {
    $hash, $path = $line -split '  ', 2
    if ((Get-FileHash -LiteralPath (Join-Path $PSScriptRoot $path) -Algorithm SHA256).Hash -ne $hash) {
        throw "Package checksum mismatch for $path"
    }
}
$temp = [System.IO.Path]::GetTempFileName()
try {
    Invoke-WebRequest -UseBasicParsing -Uri '@URL@' -OutFile $temp
    if ((Get-FileHash -LiteralPath $temp -Algorithm SHA256).Hash -ne '@SHA@') {
        throw 'Better Cubic Chunks checksum mismatch'
    }
    New-Item -ItemType Directory -Force -Path (Join-Path $mods 'ungravity'), (Join-Path $root 'config') | Out-Null
    [IO.File]::Copy($temp, (Join-Path $mods 'ungravity/@LIBRARY@'))
    [IO.File]::Copy((Join-Path $PSScriptRoot 'templates/bettercubicchunks.json'), $config)
    foreach ($path in @('@ARTIFACT@', 'ungravity/ungravity-cubic-platform.jar', 'ungravity-cubic-locator.jar')) {
        [IO.File]::Copy((Join-Path $PSScriptRoot "mods/$path"), (Join-Path $mods $path))
    }
    Write-Host 'Ungravity cubic installed. Use Forge 52.1.2 and a new Cubic Moon world.'
} finally {
    Remove-Item -LiteralPath $temp
}
