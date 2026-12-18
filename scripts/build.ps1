[CmdletBinding()]
param(
    [string[]]$Tasks = @('build'),
    [switch]$Offline
)

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$jdk = Join-Path $root '.tools\jdk-25.0.5+8'
$gradle = Join-Path $root '.tools\gradle-9.6.0\bin\gradle.bat'
$java = Join-Path $jdk 'bin\java.exe'

if (!(Test-Path -LiteralPath $java -PathType Leaf) -or !(Test-Path -LiteralPath $gradle -PathType Leaf)) {
    throw 'Pinned Java/Gradle tools are missing. Run `python scripts/bootstrap.py` first.'
}
if (!$Tasks -or $Tasks.Count -eq 0) { throw 'Provide at least one Gradle task.' }

Push-Location $root
try {
    & python (Join-Path $root 'scripts\prepare-packetevents-compile-api.py')
    if ($LASTEXITCODE -ne 0) { throw "PacketEvents compile API preparation failed with exit code $LASTEXITCODE." }
    & python (Join-Path $root 'scripts\prepare-lss-compile-api.py')
    if ($LASTEXITCODE -ne 0) { throw "LSS compile API preparation failed with exit code $LASTEXITCODE." }
}
finally { Pop-Location }

$oldJavaHome = $env:JAVA_HOME
$oldPath = $env:PATH
$env:JAVA_HOME = $jdk
$env:PATH = (Join-Path $jdk 'bin') + [IO.Path]::PathSeparator + $oldPath
$gradleArgs = @('--no-daemon')
if ($Offline) { $gradleArgs += '--offline' }
$gradleArgs += $Tasks

Push-Location $root
try {
    $quotedArgs = @($gradleArgs | ForEach-Object { '"' + ([string]$_).Replace('"', '\"') + '"' })
    $commandLine = '"' + $gradle + '" ' + ($quotedArgs -join ' ')
    & $env:ComSpec /d /q /c $commandLine
    $gradleExit = $LASTEXITCODE
    if ($gradleExit -ne 0) { throw "Gradle failed with exit code $gradleExit." }
}
finally {
    Pop-Location
    $env:JAVA_HOME = $oldJavaHome
    $env:PATH = $oldPath
}
