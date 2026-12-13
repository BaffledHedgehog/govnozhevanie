[CmdletBinding(SupportsShouldProcess)]
param(
    [Parameter(Mandatory)][string]$JarPath,
    [string]$ModId = 'govnoshevanie2',
    [ValidateRange(1, 10)][int]$KeepBackups = 1,
    [switch]$Remote,
    [switch]$WaitForCleanStop,
    [string]$ForcedStopProof,
    [switch]$RecoverWatchdogCrash
)
$ErrorActionPreference = 'Stop'
if ($ForcedStopProof -and (!$Remote -or $WaitForCleanStop -or $RecoverWatchdogCrash)) { throw 'Forced-stop proof requires remote recovery without another stop mode.' }
if ($RecoverWatchdogCrash -and !$Remote) { throw 'Watchdog recovery is only supported for an offline remote server.' }
if ($WaitForCleanStop -and (!$Remote -or $RecoverWatchdogCrash)) { throw 'Clean-stop staging requires remote deployment without watchdog recovery.' }
if ($ModId -notmatch '^[a-z][a-z0-9_-]*$') { throw 'ModId must be a simple registry namespace.' }
$root = Split-Path -Parent $PSScriptRoot
$mods = Join-Path $root 'server\mods'
$source = (Resolve-Path -LiteralPath $JarPath).Path
if ([IO.Path]::GetExtension($source) -ne '.jar') { throw 'JarPath must point to a .jar file.' }
if ($Remote) {
    if ($KeepBackups -ne 1) { throw 'Remote deployments retain one backup.' }
    if ($PSCmdlet.ShouldProcess('remote mods directory', 'Deploy verified jar after world/Ledger saves')) {
        $recoveryArguments = @()
        if ($RecoverWatchdogCrash) { $recoveryArguments += '--recover-watchdog-crash' }
        if ($WaitForCleanStop) { $recoveryArguments += '--wait-for-clean-stop' }
        if ($ForcedStopProof) { $recoveryArguments += '--forced-stop-proof'; $recoveryArguments += (Resolve-Path -LiteralPath $ForcedStopProof).Path }
        & python (Join-Path $PSScriptRoot 'remote-deploy.py') --jar $source --mod-id $ModId @recoveryArguments
        if ($LASTEXITCODE -ne 0) { throw 'Remote deployment failed; inspect the reported stage.' }
    }
    return
}
if (Get-CimInstance Win32_Process -Filter "Name = 'java.exe'" | Where-Object {
    $_.CommandLine -like "*$root*" -and $_.CommandLine -like '*fabric-server-launch*'
}) { throw 'Stop the server and wait for world/Ledger saves before deploying.' }
$stamp = Get-Date -Format 'yyyyMMdd-HHmmss'
$backupRoot = Join-Path $root 'server\backups\mods'
$backup = Join-Path $backupRoot $stamp
if ($PSCmdlet.ShouldProcess($backup, 'Create mod backup directory')) {
    New-Item -ItemType Directory -Force -Path $backup | Out-Null
}
$oldNames = @("$ModId*.jar")
# One-way rename: never leave the previous content mod beside its replacement.
if ($ModId -eq 'govnoshevanie2') { $oldNames += 'serenoteny*.jar' }
Get-ChildItem -LiteralPath $mods -File | Where-Object {
    $fileName = $_.Name
    @($oldNames | Where-Object { $fileName -like $_ }).Count -gt 0
} | ForEach-Object {
    if ($PSCmdlet.ShouldProcess($_.FullName, 'Back up existing mod jar')) {
        Move-Item -LiteralPath $_.FullName -Destination $backup
    }
}
$dest = Join-Path $mods ([IO.Path]::GetFileName($source))
if ($PSCmdlet.ShouldProcess($dest, 'Deploy mod jar')) {
    Copy-Item -LiteralPath $source -Destination $dest -Force
    Write-Host "Deployed $source to $dest. Start the server with start.bat."
}
if (Test-Path -LiteralPath $backupRoot) {
    $allowedRoot = [IO.Path]::GetFullPath($backupRoot).TrimEnd('\') + '\'
    Get-ChildItem -LiteralPath $backupRoot -Directory |
        Where-Object Name -Match '^\d{8}-\d{6}$' |
        Sort-Object Name -Descending | Select-Object -Skip $KeepBackups | ForEach-Object {
            $targetPath = [IO.Path]::GetFullPath($_.FullName)
            if (!$targetPath.StartsWith($allowedRoot, [StringComparison]::OrdinalIgnoreCase)) {
                throw "Backup cleanup escaped the mod backup directory: $targetPath"
            }
            if ($PSCmdlet.ShouldProcess($targetPath, 'Remove old mod backup')) {
                Remove-Item -LiteralPath $targetPath -Recurse -Force
            }
        }
}
