# SPDX-License-Identifier: GPL-3.0-only
param(
  [string]$JdkBin = "$env:JAVA_HOME\bin",
  [string]$AndroidJar = "$env:ANDROID_HOME\platforms\android-35\android.jar",
  [string]$BuildTools = "$env:ANDROID_HOME\build-tools\35.0.0",
  [string]$KeyDir = "$env:USERPROFILE\.cubebridge-mobile",
  [switch]$Test
)
$ErrorActionPreference = 'Stop'
function Invoke-BridgeTool([string]$File, [string[]]$Parameters) {
  & $File @Parameters
  if($LASTEXITCODE -ne 0) { throw "Build failed in $File ($LASTEXITCODE)" }
}
function Get-BridgePassword {
  $saved = Join-Path $KeyDir 'mobile.password'
  $keystore = Join-Path $KeyDir 'mobile.p12'
  if(!(Test-Path -LiteralPath $saved)){
    if(Test-Path -LiteralPath $keystore){throw 'Missing password for existing keystore'}
    $rng=[System.Security.Cryptography.RandomNumberGenerator]::Create()
    $b=[byte[]]::new(32)
    try { $rng.GetBytes($b) } finally { $rng.Dispose() }
    $sec=ConvertTo-SecureString ([Convert]::ToBase64String($b)) -AsPlainText -Force
    $sec | ConvertFrom-SecureString | Set-Content -Encoding ASCII -LiteralPath $saved
  }
  $sec=Get-Content -LiteralPath $saved | ConvertTo-SecureString
  return [Net.NetworkCredential]::new('mobile',$sec).Password
}
foreach($p in "$JdkBin\javac.exe","$JdkBin\java.exe","$JdkBin\keytool.exe",$AndroidJar,"$BuildTools\aapt2.exe","$BuildTools\lib\d8.jar","$BuildTools\lib\apksigner.jar","$BuildTools\zipalign.exe"){
  if(!(Test-Path -LiteralPath $p)) {throw "Missing tool $p"}
}
$work=Join-Path $env:TEMP ('CubeBridgeAPK-'+[Guid]::NewGuid().ToString('N').Substring(0,10))
$dest=Join-Path $PSScriptRoot 'release'
foreach($d in $work,"$work\classes","$work\dex","$work\gen","$work\cases",$KeyDir,$dest) {
  $null=New-Item -ItemType Directory -Force -Path $d
}
$sign=Join-Path $KeyDir 'mobile.p12'
$target=Join-Path $dest 'CubeBridge-Mobile-0.2.0-beta.8.apk'
Push-Location $PSScriptRoot
try {
  Invoke-BridgeTool "$BuildTools\aapt2.exe" @('compile','--dir','res','-o',"$work\res.zip")
  # Keep the author credits and redistribution terms readable in an offline APK.
  $assets=Join-Path $work 'assets'
  Copy-Item -LiteralPath 'assets' -Destination $assets -Recurse
  Copy-Item -LiteralPath 'LICENSE' -Destination (Join-Path $assets 'GPL-3.0.txt')
  Copy-Item -LiteralPath 'THIRD_PARTY_NOTICES.md','licenses/gan2x2ui.txt','licenses/smartcube-web-bluetooth.txt' -Destination $assets
  Invoke-BridgeTool "$BuildTools\aapt2.exe" @('link','-o',"$work\base.apk",'-I',$AndroidJar,'--manifest','AndroidManifest.xml','--java',"$work\gen",'-A',$assets,"$work\res.zip")
  $sources=@(Get-ChildItem -Path 'src',"$work\gen" -Recurse -Filter *.java -File | ForEach-Object {$_.FullName})
  Invoke-BridgeTool "$JdkBin\javac.exe" (@('-J-Dfile.encoding=UTF-8','--release','8','-Xlint:-options','-encoding','UTF-8','-g:none','-d',"$work\classes",'-classpath',$AndroidJar)+$sources)
  if($Test) {
    $tests=@(Get-ChildItem -Path 'tests' -Filter *.java -File -Recurse)
    Invoke-BridgeTool "$JdkBin\javac.exe" (@('--release','8','-Xlint:-options','-encoding','UTF-8','-d',"$work\cases",'-classpath',"$work\classes;$AndroidJar")+$tests.FullName)
    foreach($t in $tests) {
      if($t.Name -like '*Tests.java'){
        Invoke-BridgeTool "$JdkBin\java.exe" @('-ea','-cp',"$work\cases;$work\classes;$AndroidJar",("cn.cubebridge.mobile."+$t.BaseName))
      }
    }
  }
  Add-Type -AssemblyName System.IO.Compression.FileSystem
  [IO.Compression.ZipFile]::CreateFromDirectory("$work\classes","$work\code.jar")
  Invoke-BridgeTool "$JdkBin\java.exe" @('-cp',"$BuildTools\lib\d8.jar",'com.android.tools.r8.D8','--min-api','26','--release','--lib',$AndroidJar,'--output',"$work\dex","$work\code.jar")
  $zip=[IO.Compression.ZipFile]::Open("$work\base.apk",[IO.Compression.ZipArchiveMode]::Update)
  try { $null=[IO.Compression.ZipFileExtensions]::CreateEntryFromFile($zip,"$work\dex\classes.dex",'classes.dex') } finally { $zip.Dispose() }
  Invoke-BridgeTool "$BuildTools\zipalign.exe" @('-f','4',"$work\base.apk","$work\aligned.apk")
  $env:CB_SIGN_LOCAL=Get-BridgePassword
  if(!(Test-Path -LiteralPath $sign)) {
    Invoke-BridgeTool "$JdkBin\keytool.exe" @('-genkeypair','-storetype','PKCS12','-keystore',$sign,'-alias','mobile','-dname','CN=CubeBridge Mobile','-validity','10000','-keyalg','RSA','-keysize','3072','-storepass:env','CB_SIGN_LOCAL','-keypass:env','CB_SIGN_LOCAL')
  }
  Invoke-BridgeTool "$JdkBin\java.exe" @('-jar',"$BuildTools\lib\apksigner.jar",'sign','--ks',$sign,'--ks-key-alias','mobile','--ks-pass','env:CB_SIGN_LOCAL','--v4-signing-enabled','false','--out',"$work\signed.apk","$work\aligned.apk")
  Remove-Item Env:CB_SIGN_LOCAL -ErrorAction SilentlyContinue
  Invoke-BridgeTool "$JdkBin\java.exe" @('-jar',"$BuildTools\lib\apksigner.jar",'verify','--verbose','--print-certs',"$work\signed.apk")
  Invoke-BridgeTool "$BuildTools\zipalign.exe" @('-c','4',"$work\signed.apk")
  Copy-Item -LiteralPath "$work\signed.apk" -Destination $target -Force
  Write-Output "Verified $target"
  Write-Output (Get-FileHash -LiteralPath $target).Hash
} finally {
  Remove-Item Env:CB_SIGN_LOCAL -ErrorAction SilentlyContinue
  Pop-Location
}
