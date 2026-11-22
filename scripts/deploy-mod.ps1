[CmdletBinding(SupportsShouldProcess)]
param(
    [Parameter(Mandatory)][string]$JarPath,
    [string]$ModId = 'serenoteny'
)
$ErrorActionPreference = 'Stop'
if ($ModId -notmatch '^[a-z][a-z0-9_-]*$') { throw 'ModId must be a simple registry namespace.' }
$root = Split-Path -Parent $PSScriptRoot
$mods = Join-Path $root 'server\mods'
$source = (Resolve-Path -LiteralPath $JarPath).Path
if ([IO.Path]::GetExtension($source) -ne '.jar') { throw 'JarPath must point to a .jar file.' }
$stamp = Get-Date -Format 'yyyyMMdd-HHmmss'
$backup = Join-Path $root "server\backups\mods\$stamp"
New-Item -ItemType Directory -Force -Path $backup | Out-Null
Get-ChildItem -LiteralPath $mods -Filter "$ModId*.jar" -File | ForEach-Object {
    if ($PSCmdlet.ShouldProcess($_.FullName, 'Back up existing mod jar')) {
        Move-Item -LiteralPath $_.FullName -Destination $backup
    }
}
$dest = Join-Path $mods ([IO.Path]::GetFileName($source))
if ($PSCmdlet.ShouldProcess($dest, 'Deploy mod jar')) { Copy-Item -LiteralPath $source -Destination $dest -Force }
Write-Host "Deployed $source to $dest. Restart the server before expecting it to load."
