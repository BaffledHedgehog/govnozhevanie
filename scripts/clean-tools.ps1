#Requires -Version 5.1
<#
Manual cleanup of regenerable .tools artifacts. Run with -WhatIf to preview.
Never deletes tools, dependency jars, worlds, source files, images or credentials.
#>
[CmdletBinding(SupportsShouldProcess = $true, ConfirmImpact = 'Medium')]
param()

$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest
$projectRoot = [IO.Path]::GetFullPath((Split-Path -Parent $PSScriptRoot))
$toolsRoot = Join-Path $projectRoot '.tools'
if (!(Test-Path -LiteralPath $toolsRoot -PathType Container)) { throw "Missing tools directory: $toolsRoot" }
foreach ($directory in @($projectRoot, $toolsRoot)) {
    if ((Get-Item -LiteralPath $directory -Force).Attributes -band [IO.FileAttributes]::ReparsePoint) {
        throw "Refusing linked directory: $directory"
    }
}

function Assert-ToolPath([string]$Path) {
    $absolute = [IO.Path]::GetFullPath($Path)
    if (!$absolute.StartsWith($toolsRoot + '\', [StringComparison]::OrdinalIgnoreCase)) {
        throw "Target is outside .tools: $absolute"
    }
    $cursor = $absolute
    while ($cursor.Length -gt $toolsRoot.Length) {
        if (Test-Path -LiteralPath $cursor) {
            if ((Get-Item -LiteralPath $cursor -Force).Attributes -band [IO.FileAttributes]::ReparsePoint) {
                throw "Refusing linked target or ancestor: $cursor"
            }
        }
        $cursor = Split-Path -Parent $cursor
    }
    return $absolute
}

# No process is stopped by this script. Avoid deleting files used by a check/build.
$busy = @(Get-CimInstance Win32_Process -ErrorAction Stop | Where-Object {
    $_.Name -match '^(java|javaw|python|pythonw)\.exe$' -and $_.CommandLine -and (
        $_.CommandLine.Replace('/', '\').IndexOf($toolsRoot, [StringComparison]::OrdinalIgnoreCase) -ge 0 -or
        $_.CommandLine -match 'scripts[\\/]check-[\w-]+\.py'
    )
})
if ($busy.Count -gt 0) {
    $message = 'Tools/check processes are running (PIDs: ' + (($busy.ProcessId) -join ', ') + '). Stop them cleanly before cleanup.'
    if (!$WhatIfPreference) { throw $message }
    Write-Warning $message
}

$plan = [Collections.Generic.List[object]]::new()
$plannedFiles = [Collections.Generic.HashSet[string]]::new([StringComparer]::OrdinalIgnoreCase)
function Add-File([string]$Path, [string]$Kind) {
    if (!(Test-Path -LiteralPath $Path -PathType Leaf)) { return }
    $absolute = Assert-ToolPath $Path
    if (!$plannedFiles.Add($absolute)) { return }
    $item = Get-Item -LiteralPath $absolute -Force
    $plan.Add([pscustomobject]@{ Path = $absolute; Kind = $Kind; Bytes = [long]$item.Length })
}

# Installation archives are redundant only when the installed tools are present.
if (Test-Path -LiteralPath (Join-Path $toolsRoot 'jdk-25.0.5+8/bin/java.exe') -PathType Leaf) {
    Add-File (Join-Path $toolsRoot 'jdk.zip') 'Installed-tool archive'
}
if (Test-Path -LiteralPath (Join-Path $toolsRoot 'gradle-9.6.0/bin/gradle.bat') -PathType Leaf) {
    Add-File (Join-Path $toolsRoot 'gradle.zip') 'Installed-tool archive'
}
Add-File (Join-Path $toolsRoot 'scanner-beam-check/laser-magnet-hosting-baseline.jar') 'Completed hosting comparison'

# Only class files are removed from these audited compiler output directories.
# In particular piston-jump-compile also contains dependency jars: retain those.
$classRoots = [Collections.Generic.HashSet[string]]::new([StringComparer]::OrdinalIgnoreCase)
foreach ($name in @('combat-safety-compile', 'copper-contact-compile', 'copper-golem-path-compile',
    'dragon-combat-probe-compile', 'dragon-repeat-rewards-probe-compile', 'furnace-mixin-compile',
    'mechanics-probe-classes', 'piston-carry-compile', 'piston-jump-compile')) {
    $path = Join-Path $toolsRoot $name
    if (Test-Path -LiteralPath $path -PathType Container) { [void]$classRoots.Add((Assert-ToolPath $path)) }
}

function Has-PermanentSources([string]$ArgumentsFile) {
    if (!(Test-Path -LiteralPath $ArgumentsFile -PathType Leaf)) { return $false }
    [void](Assert-ToolPath $ArgumentsFile)
    if ((Get-Item -LiteralPath $ArgumentsFile).Length -gt 262144) { return $false }
    $found = $false
    foreach ($line in Get-Content -LiteralPath $ArgumentsFile -Encoding UTF8) {
        $source = $line.Trim().Trim('"').Replace('\', '/')
        if (!$source.EndsWith('.java', [StringComparison]::OrdinalIgnoreCase)) { continue }
        $found = $true
        $root = $projectRoot.Replace('\', '/')
        if (!$source.StartsWith($root + '/scripts/java/', [StringComparison]::OrdinalIgnoreCase) -and
            !$source.StartsWith($root + '/src/', [StringComparison]::OrdinalIgnoreCase)) { return $false }
        if (!(Test-Path -LiteralPath $source -PathType Leaf)) { return $false }
    }
    return $found
}

Add-Type -AssemblyName System.IO.Compression.FileSystem
function Is-OwnProbe([string]$Path) {
    $archive = $null; $reader = $null
    try {
        [void](Assert-ToolPath $Path)
        $archive = [IO.Compression.ZipFile]::OpenRead($Path)
        $entry = $archive.GetEntry('fabric.mod.json')
        if ($null -eq $entry -or $entry.Length -gt 65536) { return $false }
        $reader = [IO.StreamReader]::new($entry.Open())
        $metadata = $reader.ReadToEnd() | ConvertFrom-Json
        if ($null -eq $metadata.PSObject.Properties['id'] -or
            $metadata.id -eq 'govnoshevanie2' -or
            $null -eq $metadata.PSObject.Properties['entrypoints']) { return $false }
        $found = $false
        foreach ($group in $metadata.entrypoints.PSObject.Properties) {
            foreach ($entrypoint in @($group.Value)) {
                if ($entrypoint -isnot [string] -or
                    $entrypoint -notmatch '^(dev\.govnoshevanie2\.|[A-Za-z_$][\w$]*(Probe|Fixture)$)') { return $false }
                $found = $true
            }
        }
        return $found
    } catch { return $false }
    finally {
        if ($null -ne $reader) { $reader.Dispose() }
        if ($null -ne $archive) { $archive.Dispose() }
    }
}

# Keep launch helpers, compiler arguments, scratch sources and client-api dependencies. A compiled probe
# is eligible only when its compiler args point exclusively to existing repo sources.
$probeRoot = Join-Path $toolsRoot 'ronin-check'
if (Test-Path -LiteralPath $probeRoot -PathType Container) {
    [void](Assert-ToolPath $probeRoot)
    foreach ($directory in Get-ChildItem -LiteralPath $probeRoot -Directory -Force) {
        if (!$directory.Name.EndsWith('-classes', [StringComparison]::OrdinalIgnoreCase)) { continue }
        $stem = $directory.Name.Substring(0, $directory.Name.Length - '-classes'.Length)
        $arguments = Join-Path $probeRoot ($stem + '.args')
        if (Has-PermanentSources $arguments) { [void]$classRoots.Add((Assert-ToolPath $directory.FullName)) }
    }
    foreach ($jar in Get-ChildItem -LiteralPath $probeRoot -File -Filter '*.jar') {
        $arguments = Join-Path $probeRoot ($jar.BaseName + '.args')
        if ((Has-PermanentSources $arguments) -and (Is-OwnProbe $jar.FullName)) {
            Add-File $jar.FullName 'Regenerable test mod'
        }
    }
}

# Traverse only selected compiler roots, never junctions or protected content.
$protectedDirectories = @('world', 'world_nether', 'world_the_end', 'saves', 'region', 'entities', 'poi',
    'playerdata', 'assets', 'resourcepacks', 'screenshots', 'textures', 'models', 'sounds', 'libraries',
    'deps', 'client-api', 'compile-libs', 'maven')
foreach ($classRoot in $classRoots) {
    $pending = [Collections.Generic.Stack[string]]::new(); $pending.Push($classRoot)
    while ($pending.Count -gt 0) {
        $directory = Assert-ToolPath ($pending.Pop())
        foreach ($item in Get-ChildItem -LiteralPath $directory -Force) {
            if ($item.Attributes -band [IO.FileAttributes]::ReparsePoint) { continue }
            if ($item.PSIsContainer) {
                if ($protectedDirectories -notcontains $item.Name) { $pending.Push($item.FullName) }
            } elseif ($item.Extension -ieq '.class') { Add-File $item.FullName 'Regenerable compiled class' }
        }
    }
}

$bytes = [long]0
foreach ($item in $plan) { $bytes += $item.Bytes }
Write-Host ('Cleanup plan: {0} files, {1:N2} MiB' -f $plan.Count, ($bytes / 1MB))
foreach ($group in $plan | Group-Object Kind) {
    $size = [long]0; foreach ($item in $group.Group) { $size += $item.Bytes }
    Write-Host ('  {0}: {1} files, {2:N2} MiB' -f $group.Name, $group.Count, ($size / 1MB))
}

$removed = 0; $removedBytes = [long]0
foreach ($item in $plan) {
    if (!$PSCmdlet.ShouldProcess($item.Path, 'Delete ' + $item.Kind)) { continue }
    # Validate again immediately before deletion. Delete files only, never a tree.
    $absolute = Assert-ToolPath $item.Path
    if (!(Test-Path -LiteralPath $absolute -PathType Leaf)) { continue }
    Remove-Item -LiteralPath $absolute -Force -ErrorAction Stop
    $removed++; $removedBytes += $item.Bytes
}
Write-Host ('Removed: {0} files, {1:N2} MiB. Tools, dependencies, worlds and assets kept.' -f $removed, ($removedBytes / 1MB))
