[CmdletBinding()]
param(
    [int]$MaxMemoryGb = 3,
    [string]$ExtraJvmArgs = ""
)
$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$server = Join-Path $root 'server'
$java = Join-Path $root '.tools\jdk-25.0.5+8\bin\java.exe'
$jar = Join-Path $server 'fabric-server-launch.jar'
if (!(Test-Path -LiteralPath $java)) { throw "Java 25 is missing: $java" }
if (!(Test-Path -LiteralPath $jar)) { throw "Fabric launcher is missing: $jar" }
$properties = Join-Path $server 'server.properties'
if (!(Test-Path -LiteralPath $properties)) {
    Copy-Item -LiteralPath (Join-Path $server 'server.properties.example') -Destination $properties
}
if (!(Test-Path -LiteralPath (Join-Path $server 'eula.txt')) -or (Get-Content (Join-Path $server 'eula.txt') -Raw) -notmatch '(?m)^eula=true\s*$') {
    throw 'EULA is not accepted. Review Minecraft EULA, then set eula=true in server/eula.txt yourself.'
}
if ($MaxMemoryGb -lt 1) { throw 'MaxMemoryGb must be at least 1.' }
$javaArgs = @('-Xms1G', "-Xmx${MaxMemoryGb}G", '-jar', 'fabric-server-launch.jar', 'nogui')
if ($ExtraJvmArgs) { $javaArgs = @($ExtraJvmArgs.Split(' ', [StringSplitOptions]::RemoveEmptyEntries)) + $javaArgs }
Push-Location $server
try { & $java @javaArgs }
finally { Pop-Location }
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
