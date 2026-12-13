# Extract outside the game and select an empty NeoForge 21.1.219 profile.
param([Parameter(Mandatory=$true)][string]$Instance)
$ErrorActionPreference = 'Stop'
$root = (Resolve-Path -LiteralPath $Instance).Path
$mods = Join-Path $root 'mods'
$config = Join-Path $root 'config/bettercubicchunks.json'
foreach ($name in @('saves', 'world', 'server.properties', 'mods', 'config/bettercubicchunks.json')) {
    $path = Join-Path $root $name
    if ((Test-Path -LiteralPath $path -PathType Leaf) -or
        ((Test-Path -LiteralPath $path -PathType Container) -and (Get-ChildItem -LiteralPath $path -Force))) {
        throw "Select a fresh NeoForge profile. Found $path"
    }
}
foreach ($line in Get-Content -LiteralPath (Join-Path $PSScriptRoot 'checksums.sha256')) {
    $hash, $path = $line -split '  ', 2
    if ((Get-FileHash -LiteralPath (Join-Path $PSScriptRoot $path) -Algorithm SHA256).Hash -ne $hash) {
        throw "Damaged file $path"
    }
}
$downloads = @(
    @{Name='create-1.21.1-6.0.10.jar'; Url='@CREATE_URL@'; Hash='@CREATE_SHA@'},
    @{Name='@CUBIC_NAME@'; Url='@CUBIC_URL@'; Hash='@CUBIC_SHA@'}
)
$temp = Join-Path ([IO.Path]::GetTempPath()) ([IO.Path]::GetRandomFileName())
New-Item -ItemType Directory -Path $temp | Out-Null
try {
    foreach ($item in $downloads) {
        $file = Join-Path $temp $item.Name
        Invoke-WebRequest -UseBasicParsing -Uri $item.Url -OutFile $file
        if ((Get-FileHash -LiteralPath $file -Algorithm SHA256).Hash -ne $item.Hash) {
            throw "Download checksum mismatch for $file"
        }
    }
    New-Item -ItemType Directory -Force -Path $mods, (Join-Path $root 'config') | Out-Null
    [IO.File]::Copy((Join-Path $PSScriptRoot 'templates/bettercubicchunks.json'), $config)
    foreach ($item in $downloads) {
        [IO.File]::Copy((Join-Path $temp $item.Name), (Join-Path $mods $item.Name))
    }
    [IO.File]::Copy((Join-Path $PSScriptRoot 'mods/@ARTIFACT@'), (Join-Path $mods '@ARTIFACT@'))
    Write-Host 'Installed Ungravity, Create and Better Cubic Chunks. Use NeoForge 21.1.219 with a new world.'
} finally {
    Remove-Item -LiteralPath $temp -Recurse -Force
}
