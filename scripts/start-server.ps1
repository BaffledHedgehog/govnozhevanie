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
$builtMod = Join-Path $root 'build\libs\govnoshevanie2-0.1.0.jar'
$installedMod = Join-Path $server 'mods\govnoshevanie2-0.1.0.jar'
if ((Test-Path -LiteralPath $builtMod) -and (!(Test-Path -LiteralPath $installedMod) -or
        (Get-FileHash -LiteralPath $builtMod).Hash -ne (Get-FileHash -LiteralPath $installedMod).Hash)) {
    & (Join-Path $PSScriptRoot 'deploy-mod.ps1') -JarPath $builtMod
}
$properties = Join-Path $server 'server.properties'
if (!(Test-Path -LiteralPath $properties)) {
    Copy-Item -LiteralPath (Join-Path $server 'server.properties.example') -Destination $properties
}
$redirectConfigPath = Join-Path $server 'config\govnoshevanie2\local-redirect.json'
if (!(Test-Path -LiteralPath $redirectConfigPath)) { throw "Local redirect config is missing: $redirectConfigPath" }
$redirectConfig = Get-Content -LiteralPath $redirectConfigPath -Raw -Encoding UTF8 | ConvertFrom-Json
$propertyLines = Get-Content -LiteralPath $properties -Encoding UTF8
if (![string]::IsNullOrWhiteSpace([string]$redirectConfig.motd)) {
    # Java properties are ISO-8859-1; escape Unicode, including the section sign, explicitly.
    $escapedMotd = -join (([string]$redirectConfig.motd).ToCharArray() | ForEach-Object {
        if ([int][char]$_ -gt 127) { '\u{0:x4}' -f [int][char]$_ } else { [string]$_ }
    })
    $motdLine = 'motd=' + $escapedMotd
    # Keep the local dedicated server's advertised MOTD aligned with the remote server.
    if ($propertyLines -match '^motd=') {
        $propertyLines = @($propertyLines | ForEach-Object { if ($_ -match '^motd=') { $motdLine } else { $_ } })
    } else { $propertyLines += $motdLine }
}
# The local host must let every connecting player reach the pre-login transfer handler.
if ($propertyLines -match '^white-list=') {
    $propertyLines = @($propertyLines | ForEach-Object { if ($_ -match '^white-list=') { 'white-list=false' } else { $_ } })
} else { $propertyLines += 'white-list=false' }
$asciiPropertyLines = foreach ($line in $propertyLines) {
    -join ($line.ToCharArray() | ForEach-Object {
        if ([int][char]$_ -gt 127) { '\u{0:x4}' -f [int][char]$_ } else { [string]$_ }
    })
}
[IO.File]::WriteAllLines($properties, $asciiPropertyLines, [Text.Encoding]::ASCII)
if (!(Test-Path -LiteralPath (Join-Path $server 'eula.txt')) -or (Get-Content (Join-Path $server 'eula.txt') -Raw) -notmatch '(?m)^eula=true\s*$') {
    throw 'EULA is not accepted. Review Minecraft EULA, then set eula=true in server/eula.txt yourself.'
}
if ($MaxMemoryGb -lt 1) { throw 'MaxMemoryGb must be at least 1.' }
$javaArgs = @('-Xms1G', "-Xmx${MaxMemoryGb}G", '-jar', 'fabric-server-launch.jar', 'nogui')
if ($ExtraJvmArgs) { $javaArgs = @($ExtraJvmArgs.Split(' ', [StringSplitOptions]::RemoveEmptyEntries)) + $javaArgs }
$broadcastJob = $null
if ($redirectConfig.enabled) {
    if ([string]::IsNullOrWhiteSpace([string]$redirectConfig.motd)) { throw 'Enabled local redirect config must include a MOTD.' }
    if ([int]$redirectConfig.lanAnnouncementPort -lt 1 -or [int]$redirectConfig.lanAnnouncementPort -gt 65535) { throw 'LAN announcement port must be between 1 and 65535.' }
    $broadcastMotd = [string]$redirectConfig.motd
    $broadcastPort = [int]$redirectConfig.lanAnnouncementPort
    $broadcastJob = Start-Job -ArgumentList $broadcastMotd, $broadcastPort -ScriptBlock {
        param($Motd, $Port)
        $client = [System.Net.Sockets.UdpClient]::new()
        try {
            $client.Ttl = 1
            $destination = [System.Net.IPAddress]::Parse('224.0.2.60')
            $bytes = [Text.Encoding]::UTF8.GetBytes("[MOTD]$Motd[/MOTD][AD]$Port[/AD]")
            while ($true) {
                try { [void]$client.Send($bytes, $bytes.Length, [System.Net.IPEndPoint]::new($destination, 4445)) }
                catch { break }
                Start-Sleep -Milliseconds 1500
            }
        } finally { $client.Dispose() }
    }
}
Push-Location $server
try { & $java @javaArgs }
finally {
    Pop-Location
    if ($broadcastJob) {
        Stop-Job -Job $broadcastJob -ErrorAction SilentlyContinue
        Remove-Job -Job $broadcastJob -Force -ErrorAction SilentlyContinue
    }
}
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
