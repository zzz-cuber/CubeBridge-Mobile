# SPDX-License-Identifier: GPL-3.0-only
param(
  [string]$JdkBin = "$env:JAVA_HOME\bin",
  [string]$AndroidJar = "$env:ANDROID_HOME\platforms\android-35\android.jar",
  [string]$BuildTools = "$env:ANDROID_HOME\build-tools\35.0.0",
  [string]$KeyDir = "$env:USERPROFILE\.cubebridge-mobile",
  [string]$KotlinCache = "$env:LOCALAPPDATA\CubeBridgeBuild\kotlin-2.0.21",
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
# Pin the upstream project's Kotlin compiler and every JVM dependency.
# Only kotlin-stdlib is included in the app. No installer or runtime downloads.
function Get-BridgeKotlinDependencies {
  $null=New-Item -ItemType Directory -Force -Path $KotlinCache
  foreach($line in Get-Content -LiteralPath "$PSScriptRoot\g2m\dependencies.txt"){
    if($line -notmatch '^([a-f0-9]{64})  ([a-zA-Z0-9_./-]+\.jar)$'){throw 'Invalid Kotlin dependency entry'}
    $digest=$Matches[1];$rel=$Matches[2]
    $file=Join-Path $KotlinCache ([IO.Path]::GetFileName($rel))
    if(!(Test-Path -LiteralPath $file)){
      $temp=$file+'.'+[Guid]::NewGuid().ToString('N')+'.part'
      Invoke-WebRequest -UseBasicParsing -Uri "https://repo.maven.apache.org/maven2/$rel" -OutFile $temp
      if((Get-FileHash -Algorithm SHA256 -LiteralPath $temp).Hash -ne $digest){throw "Unexpected download digest for $rel"}
      Move-Item -LiteralPath $temp -Destination $file
    }
    if((Get-FileHash -Algorithm SHA256 -LiteralPath $file).Hash -ne $digest){throw "Kotlin cache digest mismatch for $file"}
    (Resolve-Path -LiteralPath $file).Path
  }
}
# One release version must appear in the APK name, embedded help and diagnostics.
[xml]$manifest=Get-Content -LiteralPath (Join-Path $PSScriptRoot 'AndroidManifest.xml') -Encoding UTF8 -Raw
$releaseName=$manifest.manifest.GetAttribute('versionName','http://schemas.android.com/apk/res/android')
if($releaseName -notmatch '^[0-9]+[.][0-9]+[.][0-9]+(-[a-z]+[.][0-9]+)?$'){throw 'Unexpected Android version name'}
foreach($part in 'src/cn/cubebridge/mobile/RelayService.java','src/cn/cubebridge/mobile/screen/NativePanel.java','assets/index.html','THIRD_PARTY_NOTICES.md'){
  $body=Get-Content -LiteralPath (Join-Path $PSScriptRoot $part) -Encoding UTF8 -Raw
  if(!$body.Contains($releaseName)){throw "Missing $releaseName in $part"}
}
$kc=@(Get-BridgeKotlinDependencies)
$std=$kc | Where-Object {$_ -like '*kotlin-stdlib-2.0.21.jar'}
$annotations=$kc | Where-Object {$_ -like '*annotations-13.0.jar'}
foreach($p in "$JdkBin\javac.exe","$JdkBin\java.exe","$JdkBin\keytool.exe",$AndroidJar,"$BuildTools\aapt2.exe","$BuildTools\lib\d8.jar","$BuildTools\lib\apksigner.jar","$BuildTools\zipalign.exe"){
  if(!(Test-Path -LiteralPath $p)) {throw "Missing tool $p"}
}
$work=Join-Path $env:TEMP ('CubeBridgeAPK-'+[Guid]::NewGuid().ToString('N').Substring(0,10))
$dest=Join-Path $PSScriptRoot 'release'
foreach($d in $work,"$work\classes","$work\dex","$work\gen","$work\cases",$KeyDir,$dest) {
  $null=New-Item -ItemType Directory -Force -Path $d
}
$sign=Join-Path $KeyDir 'mobile.p12'
$target=Join-Path $dest ("CubeBridge-Mobile-"+$releaseName+".apk")
Push-Location $PSScriptRoot
try {
  Invoke-BridgeTool "$BuildTools\aapt2.exe" @('compile','--dir','res','-o',"$work\res.zip")
  # Keep the author credits and redistribution terms readable in an offline APK.
  $assets=Join-Path $work 'assets'
  Copy-Item -LiteralPath 'assets' -Destination $assets -Recurse
  Copy-Item -LiteralPath 'LICENSE' -Destination (Join-Path $assets 'GPL-3.0.txt')
  Copy-Item -LiteralPath 'THIRD_PARTY_NOTICES.md','licenses/gan2x2ui.txt','licenses/smartcube-web-bluetooth.txt','licenses/G2M-Bridge.txt','licenses/Kotlin-Apache-2.0.txt','licenses/Alex-Beng-MIT.txt' -Destination $assets
  Invoke-BridgeTool "$BuildTools\aapt2.exe" @('link','-o',"$work\base.apk",'-I',$AndroidJar,'--manifest','AndroidManifest.xml','--java',"$work\gen",'-A',$assets,"$work\res.zip")
  $sources=@(Get-ChildItem -Path 'src',"$work\gen" -Recurse -Filter *.java -File | ForEach-Object {$_.FullName})
  # Build the G2M worker independently. Java owns the UI, scanner and foreground service.
  $g2m=Join-Path $work 'g2m.jar'
  Invoke-BridgeTool "$JdkBin\java.exe" @('-cp',($kc -join ';'),'org.jetbrains.kotlin.cli.jvm.K2JVMCompiler','-no-stdlib','-no-reflect','-no-jdk','-jvm-target','17','-classpath',"$AndroidJar;$std;$annotations",'-d',$g2m,'g2m/G2mSession.kt','g2m/G2mForward.kt','g2m/BridgeProtocol.kt','g2m/G2mReverse.kt','g2m/G2mRadio.kt')
  Invoke-BridgeTool "$JdkBin\javac.exe" (@('-J-Dfile.encoding=UTF-8','--release','8','-Xlint:-options','-encoding','UTF-8','-g:none','-d',"$work\classes",'-classpath',"$AndroidJar;$g2m;$std")+$sources)
  if($Test) {
    Invoke-BridgeTool "$JdkBin\java.exe" @('-cp',($kc -join ';'),'org.jetbrains.kotlin.cli.jvm.K2JVMCompiler','-no-stdlib','-no-reflect','-no-jdk','-jvm-target','17','-classpath',"$AndroidJar;$std;$annotations;$g2m",'-d',"$work\reverse-tests.jar",'qa/g2m/ReverseTests.kt')
    Invoke-BridgeTool "$JdkBin\java.exe" @('-ea','-cp',"$work\reverse-tests.jar;$g2m;$std",'com.example.cubebridge.ReverseTests')
    $tests=@(Get-ChildItem -Path 'tests' -Filter *.java -File -Recurse)
    Invoke-BridgeTool "$JdkBin\javac.exe" (@('--release','8','-Xlint:-options','-encoding','UTF-8','-d',"$work\cases",'-classpath',"$work\classes;$g2m;$std;$AndroidJar")+$tests.FullName)
    $qaPath="$work\cases;$work\classes;$g2m;$std;$AndroidJar"
    Invoke-BridgeTool "$JdkBin\javac.exe" @('--release','8','-Xlint:-options','-encoding','UTF-8','-d',"$work\cases",'-classpath',$qaPath,'qa/g2m/G2mTests.java')
    Invoke-BridgeTool "$JdkBin\java.exe" @('-ea','-cp',$qaPath,'cn.cubebridge.mobile.G2mTests')
    foreach($t in $tests) {
      if($t.Name -like '*Tests.java'){
        Invoke-BridgeTool "$JdkBin\java.exe" @('-ea','-cp',"$work\cases;$work\classes;$g2m;$std;$AndroidJar",("cn.cubebridge.mobile."+$t.BaseName))
      }
    }
  }
  Add-Type -AssemblyName System.IO.Compression.FileSystem
  [IO.Compression.ZipFile]::CreateFromDirectory("$work\classes","$work\code.jar")
  Invoke-BridgeTool "$JdkBin\java.exe" @('-cp',"$BuildTools\lib\d8.jar",'com.android.tools.r8.D8','--min-api','26','--release','--lib',$AndroidJar,'--output',"$work\dex","$work\code.jar",$g2m,$std)
  if(Test-Path -LiteralPath "$work\dex\classes2.dex"){throw 'Unexpected multidex output'}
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
