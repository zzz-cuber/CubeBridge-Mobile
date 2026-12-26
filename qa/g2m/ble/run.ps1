# SPDX-License-Identifier: GPL-3.0-only
# Run after build.ps1 has prepared the Kotlin dependencies. No device or network needed.
param(
  [string]$JdkBin="$env:JAVA_HOME\bin",
  [string]$AndroidJar="$env:ANDROID_HOME\platforms\android-35\android.jar",
  [string]$KotlinCache="$env:LOCALAPPDATA\CubeBridgeBuild\kotlin-2.0.21"
)
$ErrorActionPreference='Stop'
$root=(Resolve-Path "$PSScriptRoot\..\..\..").Path
$central="$root\qa\ble\central\android"
$periph="$root\qa\ble\periph\android"
$work=Join-Path $env:TEMP ("G2m-BLE-"+[Guid]::NewGuid().ToString('N'))
$null=New-Item -ItemType Directory -Path $work
$std="$KotlinCache\kotlin-stdlib-2.0.21.jar"
$annotations="$KotlinCache\annotations-13.0.jar"
$jars=foreach($row in Get-Content "$root\g2m\dependencies.txt"){
    if($row -notmatch '^([a-f0-9]{64})  ([a-zA-Z0-9_./-]+\.jar)$'){throw "Invalid Kotlin dependency"}
    $file=Join-Path $KotlinCache ([IO.Path]::GetFileName($Matches[2]))
    if((Get-FileHash $file -Algorithm SHA256).Hash -ne $Matches[1]){throw "Kotlin dependency digest mismatch"}
    $file
}
$source=@('BridgeProtocol','G2mForward','G2mReverse','G2mRadio','G2mSession') |
  ForEach-Object { "$root\g2m\$_.kt" }
& "$JdkBin\java.exe" -cp ($jars -join ';') org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect -no-jdk -jvm-target 17 -classpath "$AndroidJar;$std;$annotations" -d "$work\engine.jar" $source
if($LASTEXITCODE -ne 0){throw 'G2M Kotlin compile failed'}
# Compile against the real Android API above. Link the same bytecode to test-only
# stubs at run time, including the small immutable stubs used by qa/ble.
$fixtures=@(
  "$central\bluetooth\BluetoothDevice.java","$central\bluetooth\BluetoothGattCallback.java",
  "$central\bluetooth\le\ScanResult.java","$central\bluetooth\le\ScanRecord.java",
  "$central\util\SparseArray.java","$periph\bluetooth\BluetoothAdapter.java",
  "$periph\bluetooth\BluetoothProfile.java","$periph\bluetooth\BluetoothGattServerCallback.java",
  "$periph\bluetooth\BluetoothManager.java","$periph\bluetooth\le\AdvertiseCallback.java",
  "$periph\bluetooth\le\AdvertiseData.java","$periph\bluetooth\le\AdvertiseSettings.java",
  "$periph\os\Build.java","$periph\os\Looper.java","$periph\os\ParcelUuid.java","$periph\os\SystemClock.java"
)
$files=(Get-ChildItem -LiteralPath $PSScriptRoot -Filter *.java).FullName
$cp="$work\engine.jar;$std"
& "$JdkBin\javac.exe" --release 17 -encoding UTF-8 -classpath $cp -d $work $files $fixtures
if($LASTEXITCODE -ne 0){throw 'G2M BLE fixture compile failed'}
& "$JdkBin\java.exe" -ea -cp "$work;$cp" G2mBleTest
if($LASTEXITCODE -ne 0){throw 'G2M BLE replay failed'}
