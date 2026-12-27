# SPDX-License-Identifier: GPL-3.0-only
# Run with a local ZIP of poliva/smartcube-web-bluetooth, e.g. commit
# 2077416d6c828ec926dee424cf1bbfe4c0f25a47. No network access or capture extraction.
# -RequireQiyiSC fails if this archive has no QY-QYSC-S session with moves.
param(
  [Parameter(Mandatory=$true)][string]$Zip,
  [string]$JdkBin="$env:JAVA_HOME\bin",
  [string]$AndroidJar="$env:ANDROID_HOME\platforms\android-35\android.jar",
  [string]$KotlinCache="$env:LOCALAPPDATA\CubeBridgeBuild\kotlin-2.0.21",
  [switch]$RequireQiyiSC
)
$ErrorActionPreference='Stop'
Add-Type -AssemblyName System.IO.Compression.FileSystem
$source=Join-Path $PSScriptRoot '../../src/cn/cubebridge/mobile'
$work=Join-Path ([IO.Path]::GetTempPath()) ('cb-gyro-'+[guid]::NewGuid().ToString('N'))
$root=(Resolve-Path "$PSScriptRoot\..\..").Path
$null=New-Item -ItemType Directory -Path $work
$std="$KotlinCache\kotlin-stdlib-2.0.21.jar"
$annotations="$KotlinCache\annotations-13.0.jar"
$jars=foreach($row in Get-Content "$root\g2m\dependencies.txt"){
    if($row -notmatch '^([a-f0-9]{64})  ([a-zA-Z0-9_./-]+\.jar)$'){throw "Invalid Kotlin dependency"}
    $file=Join-Path $KotlinCache ([IO.Path]::GetFileName($Matches[2]))
    if((Get-FileHash $file -Algorithm SHA256).Hash -ne $Matches[1]){throw "Kotlin dependency digest mismatch"}
    $file
}
$engineFiles=@('BridgeProtocol','G2mReverse') |
  ForEach-Object { "$root\g2m\$_.kt" }
& "$JdkBin\java.exe" -cp ($jars -join ';') org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect -no-jdk -jvm-target 17 -classpath "$AndroidJar;$std;$annotations" -d "$work\engine.jar" $engineFiles
if($LASTEXITCODE -ne 0){throw 'G2M Kotlin compile failed'}
$cp="$work\engine.jar;$std"
$files=@('Wire','Cube','Attitude','InputProfile','InputCodec','InputWindow','QiyiTurns','GanTurnWindow','Frames','LiveFrames','OutputCodec','QiyiBridge','MoyuBridge','GanBridge','GanTwo','GanFour','LocalCheck') |
  ForEach-Object { Join-Path $source "$_.java" }
$fixturePath=Join-Path $PSScriptRoot '../../tests/cn/cubebridge/mobile'
$files+=@((Join-Path $fixturePath 'Pocket.java'),(Join-Path $fixturePath 'TwoInput.java'))
& "$JdkBin/javac.exe" --release 8 -Xlint:-options -encoding UTF-8 -classpath $cp -d $work $files (Join-Path $PSScriptRoot 'Replay.java')
if ($LASTEXITCODE) { throw 'Replay compilation failed' }

$archive=[IO.Compression.ZipFile]::OpenRead((Resolve-Path -LiteralPath $Zip).Path)
try {
  $lines=[Collections.Generic.List[string]]::new()
  $sessions=0
  $scSessions=0
  foreach($entry in $archive.Entries) {
    if($entry.FullName -notmatch '(^|/)captures/fixture_[^/]+\.json$') { continue }
    if($entry.Length -gt 16MB) { throw 'Unexpected fixture size' }
    $reader=[IO.StreamReader]::new($entry.Open())
    try { $fixture=ConvertFrom-Json -InputObject $reader.ReadToEnd() }
    finally { $reader.Dispose() }
    if($fixture.format -ne 'smartcube-fixture' -or $fixture.version -ne 1) { continue }
    $protocol=$fixture.protocol.id
    $name=$fixture.device.name
    $order=3
    $gen=0
    if($protocol -in 'gan-gen2','gan-gen4') {
      $brand='gan'
      $gen=$protocol.Substring(7)
      $label='GAN-Gen'+$gen
      if($name -match '^(GANi4|GAN12uiFp|GAN12ui|GAN16ui|GANic)') { $label=$Matches[1] }
    } elseif($protocol -eq 'moyu32') {
      $brand='moyu'
      $label='WCU'
      if($name -match '^WCU_(MY[0-9]{2})') { $label=$Matches[1] }
      if($label -eq 'MY22') { $order=2 }
    } elseif($protocol -eq 'qiyi') {
      $brand='qiyi'
      $label=if($name -like 'XMD-*') {'XMD'} elseif($name -like 'QY-QYSC-S-*' -and $fixture.events.event.type -contains 'MOVE') {'QYSC-S'} else {'QYSC'}
    } else { continue }
    # Skip the unannotated MY22 dump. A zero-gyro control must have other reference events.
    if(!$fixture.events.Count) { continue }
    if($label -eq 'QYSC-S') { $scSessions++ }
    # GAN traces have sparse position probes, while SC/MY3 also label every turn.
    $moveCheck=$order -eq 3 -and $fixture.events.event.type -contains 'MOVE'
    if ($label -in 'MY32','MY33' -and !$moveCheck) { throw "Missing $label move reference" }
    $mac=$fixture.device.mac
    if($mac -notmatch '^([0-9a-f]{2}:){5}[0-9a-f]{2}$') { throw 'Missing fixture device field' }
    $sessions++
    $mode=if($moveCheck){'moves'}else{'poses'}
    $lines.Add("$label-$sessions $brand $gen $order $mac $mode")
    $notifications=0
    $connected=$false
    foreach($packet in $fixture.traffic) {
      if($packet.op -eq 'marker' -and $packet.data -eq 'connected') {
        $lines.Add('connected')
        $connected=$true
      }
      if($packet.op -ne 'notify') { continue }
      $lines.Add($packet.data)
      $notifications++
    }
    if(!$notifications) { throw 'Empty notification stream' }
    if(!$connected) { throw 'Missing capture reference boundary' }
    $lines.Add('events')
    foreach($item in $fixture.events) {
      if($moveCheck -and $item.event.type -eq 'MOVE') {
        # poliva 2077416d labels inverse turns 1 for GAN and SC but 2 for MoYu.
        $directions=if($brand -eq 'moyu'){'^[02]$'}else{'^[01]$'}
        if($item.event.face -notmatch '^[0-5]$' -or $item.event.direction -notmatch $directions) {
          throw "Unexpected $label move reference"
        }
        $direction=[int]($item.event.direction -ne 0)
        $lines.Add("MOVE $($item.event.face) $direction")
        continue
      }
      if($moveCheck -and $item.event.type -eq 'FACELETS') {
        if($item.event.facelets -cnotmatch '^[URFDLB]{54}$') { throw "Unexpected $label facelet reference" }
        $lines.Add("FACELETS $($item.event.facelets)")
        continue
      }
      if($item.event.type -ne 'GYRO') { continue }
      $q=$item.event.quaternion
      $lines.Add([String]::Format([Globalization.CultureInfo]::InvariantCulture,
        '{0:R} {1:R} {2:R} {3:R}',[double]$q.x,[double]$q.y,[double]$q.z,[double]$q.w))
    }
    $lines.Add('end')
  }
  if($RequireQiyiSC -and !$scSessions) { throw 'No QY-QYSC-S session with moves found' }
  $lines | & "$JdkBin/java.exe" -ea -cp "$work;$cp" cn.cubebridge.mobile.Replay
  if ($LASTEXITCODE) { throw 'Gyro replay failed' }
} finally {
  $archive.Dispose()
}
