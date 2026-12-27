# SPDX-License-Identifier: GPL-3.0-only
param([string]$JdkBin="$env:JAVA_HOME\bin")
$ErrorActionPreference='Stop'
$source=Join-Path $PSScriptRoot '..\..\src\cn\cubebridge\mobile'
$common=Get-ChildItem -LiteralPath $source -Filter '*.java' -File |
  Where-Object { $_.Name -notin @('Virtual.java','Physical.java','SelfCheck.java','MainActivity.java','RelayService.java','G2mHost.java','BroadcastDialog.java','BuddyRadio.java','BuddySetup.java') }
$work=Join-Path $env:TEMP ('CubeBridgeBLE-'+[Guid]::NewGuid().ToString('N'))
foreach($job in @(@{name='central';file='Physical';test='FakeGatt'},@{name='periph';file='Virtual';test='GattSimulation'})){
  $out=Join-Path $work $job.name
  $null=New-Item -ItemType Directory -Path $out -Force
  $fakes=Get-ChildItem -LiteralPath (Join-Path $PSScriptRoot $job.name) -Filter '*.java' -Recurse -File
  $files=$common.FullName+$fakes.FullName+@((Join-Path $PSScriptRoot '../../tests/cn/cubebridge/mobile/LegacyOutput.java'),(Join-Path $source ($job.file+'.java')))
  & "$JdkBin\javac.exe" --release 8 -Xlint:-options -encoding UTF-8 -d $out $files
  if($LASTEXITCODE -ne 0){throw "compile failed $($job.name)"}
  & "$JdkBin\java.exe" -ea -cp $out ("cn.cubebridge.mobile."+$job.test)
  if($LASTEXITCODE -ne 0){throw "test failed $($job.name)"}
  if($job.name -eq 'periph'){
    & "$JdkBin\java.exe" -ea -cp $out cn.cubebridge.mobile.MotionSimulation
    if($LASTEXITCODE -ne 0){throw "motion matrix failed"}
    & "$JdkBin\java.exe" -ea -cp $out cn.cubebridge.mobile.ThreeSimulation
    if($LASTEXITCODE -ne 0){throw "three-layer receiver simulation failed"}
  }
}
