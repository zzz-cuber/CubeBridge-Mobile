# SPDX-License-Identifier: GPL-3.0-only
# Portable offline check. See README.md for preparing the external dependencies.
param(
    [Parameter(Mandatory=$true)][string]$Zip,
    [Parameter(Mandatory=$true)][string]$Modules,
    [Parameter(Mandatory=$true)][string]$Esbuild,
    [string]$JdkBin="$env:JAVA_HOME\bin"
)
$ErrorActionPreference="Stop"
$archive=(Resolve-Path -LiteralPath $Zip).Path
$nodeModules=(Resolve-Path -LiteralPath $Modules).Path
$compiler=(Resolve-Path -LiteralPath $Esbuild).Path
$tools=(Resolve-Path -LiteralPath $JdkBin).Path
$src=(Resolve-Path -LiteralPath (Join-Path $PSScriptRoot "../../src/cn/cubebridge/mobile")).Path
if ((Get-FileHash -LiteralPath $archive -Algorithm SHA256).Hash -ne "78915a064a43130ad2e0a8d58c1eadba7274de14a71a38f0e76521bc37caa094") {
    throw "Expected the codeload ZIP for poliva/smartcube-web-bluetooth commit 2077416d6c828ec926dee424cf1bbfe4c0f25a47."
}
Add-Type -AssemblyName System.IO.Compression.FileSystem
$temp=[IO.Path]::GetFullPath([IO.Path]::GetTempPath())
$leaf="cb-client-"+[Guid]::NewGuid().ToString('N')
$dir=[IO.Path]::GetFullPath((Join-Path $temp $leaf))
$originalNodePath=$env:NODE_PATH
New-Item -ItemType Directory -Path $dir | Out-Null
try {
    $out=Join-Path $dir 'classes'
    New-Item -ItemType Directory -Path $out | Out-Null
    $common=(Get-ChildItem -LiteralPath $src -Filter '*.java' -File | Where-Object {
        $_.Name -notin @('Physical.java','Virtual.java','SelfCheck.java','MainActivity.java','RelayService.java','G2mHost.java','BroadcastDialog.java','BuddyRadio.java','BuddySetup.java')
    }).FullName
    & "$tools\javac.exe" --release 8 -Xlint:-options -encoding UTF-8 -d $out $common (Join-Path $PSScriptRoot "ClientPeripheral.java")
    if ($LASTEXITCODE -ne 0) {throw "Could not compile virtual peripheral"}
    $zipData=[IO.Compression.ZipFile]::OpenRead($archive)
    try {
        foreach ($entry in $zipData.Entries) {
            if ($entry.FullName -notmatch '^[^/]+/(src/[\w./-]+\.ts|package\.json|tsconfig\.json|LICENSE\.txt)$') {continue}
            $path=[IO.Path]::GetFullPath((Join-Path $dir $Matches[1]))
            if (!$path.StartsWith($dir+[IO.Path]::DirectorySeparatorChar,[StringComparison]::OrdinalIgnoreCase)) {throw 'Invalid path'}
            [IO.Directory]::CreateDirectory([IO.Path]::GetDirectoryName($path)) | Out-Null
            [IO.Compression.ZipFileExtensions]::ExtractToFile($entry,$path)
        }
    } finally { $zipData.Dispose() }
    Copy-Item -LiteralPath (Join-Path $PSScriptRoot "Check.ts") -Destination $dir
    $env:NODE_PATH=$nodeModules
    & $compiler (Join-Path $dir 'Check.ts') --bundle --packages=external --platform=node "--outfile=$dir\check.cjs" --log-level=warning
    if ($LASTEXITCODE -ne 0) {throw 'Could not bundle test client'}
    & node --no-experimental-global-navigator --max-old-space-size=100 (Join-Path $dir 'check.cjs') "$tools\java.exe" $out
    if ($LASTEXITCODE -ne 0) {throw 'Independent driver check failed'}
} finally {
    $env:NODE_PATH=$originalNodePath
    $real=(Resolve-Path -LiteralPath $dir).Path
    if ($real -eq [IO.Path]::GetFullPath((Join-Path $temp $leaf)) -and $leaf -match '^cb-client-[0-9a-f]{32}$') {
        Remove-Item -LiteralPath $real -Recurse -Force
    }
}
