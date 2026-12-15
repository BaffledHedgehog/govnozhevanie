[CmdletBinding()]
param([switch]$Offline, [switch]$Clean)

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$jdk = Join-Path $root '.tools\jdk-25.0.5+8'
$gradle = Join-Path $root '.tools\gradle-9.6.0\bin\gradle.bat'
$java = Join-Path $jdk 'bin\java.exe'

if (!(Test-Path -LiteralPath $java -PathType Leaf) -or !(Test-Path -LiteralPath $gradle -PathType Leaf)) {
    throw 'Pinned Java/Gradle tools are missing. Run `python scripts/bootstrap.py` first.'
}

$oldJavaHome = $env:JAVA_HOME
$oldPath = $env:PATH
$env:JAVA_HOME = $jdk
$env:PATH = (Join-Path $jdk 'bin') + [IO.Path]::PathSeparator + $oldPath
$arguments = @('--no-daemon', '--max-workers=2')
if ($Offline) { $arguments += '--offline' }
if ($Clean) { $arguments += @('clean', 'build') }
else { $arguments += @('build') }

Push-Location (Join-Path $root 'voxy-compat')
try {
    $quoted = @($arguments | ForEach-Object { '"' + ([string]$_).Replace('"', '\"') + '"' })
    $commandLine = '"' + $gradle + '" ' + ($quoted -join ' ')
    & $env:ComSpec /d /q /c $commandLine
    if ($LASTEXITCODE -ne 0) { throw "Voxy compatibility Gradle build failed with exit code $LASTEXITCODE." }
}
finally {
    Pop-Location
    $env:JAVA_HOME = $oldJavaHome
    $env:PATH = $oldPath
}
