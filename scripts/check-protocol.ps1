param(
    [string]$HostName = "127.0.0.1",
    [int]$Port = 25565,
    [ValidateRange(1, 120)][int]$Seconds = 15,
    [string]$Name = "GV2ProtoTest",
    [string[]]$Expected = @()
)
$ErrorActionPreference = "Stop"
$repo = Split-Path -Parent $PSScriptRoot
$work = Join-Path $repo ".tools\protocol"
$classes = Join-Path $work "classes-$PID"
$safeWork = [IO.Path]::GetFullPath($work).TrimEnd([IO.Path]::DirectorySeparatorChar) + [IO.Path]::DirectorySeparatorChar
$safeClasses = [IO.Path]::GetFullPath($classes)
if (-not $safeClasses.StartsWith($safeWork, [StringComparison]::OrdinalIgnoreCase)) { throw "Refusing cleanup outside .tools/protocol: $safeClasses" }
New-Item -ItemType Directory -Path $work -Force | Out-Null
New-Item -ItemType Directory -Path $classes -Force | Out-Null
Push-Location $work
try {
    $javaRoot = Join-Path $repo ".tools\jdk-25.0.5+8\bin"
    $merged = Join-Path $env:USERPROFILE ".gradle\caches\fabric-loom\26.3\minecraft-merged.jar"
    if (!(Test-Path -LiteralPath $merged -PathType Leaf)) { throw "26.3 minecraft-merged.jar not found in the Gradle Loom cache" }
    $deps = (Get-ChildItem (Join-Path $repo "server\libraries") -Filter "*.jar" -Recurse | ForEach-Object FullName) -join ";"
    $cp = "$merged;$deps"
    & (Join-Path $javaRoot "javac.exe") -J-Xmx256m -encoding UTF-8 -cp $cp -d $classes (Join-Path $PSScriptRoot "java\ProtocolProbe.java")
    if ($LASTEXITCODE -ne 0) { throw "ProtocolProbe compilation failed ($LASTEXITCODE)" }
    $probeJavaArgs = @("-Xms64m", "-Xmx512m", "-Dlog4j2.disableJmx=true", "-cp", "$classes;$cp", "ProtocolProbe", $HostName, "$Port", "$Seconds", $Name) + $Expected
    & (Join-Path $javaRoot "java.exe") @probeJavaArgs
    if ($LASTEXITCODE -ne 0) { throw "ProtocolProbe failed ($LASTEXITCODE)" }
}
finally {
    Pop-Location
    $resolvedClasses = (Resolve-Path -LiteralPath $classes -ErrorAction SilentlyContinue).Path
    if ($resolvedClasses -and [IO.Path]::GetFullPath($resolvedClasses).StartsWith($safeWork, [StringComparison]::OrdinalIgnoreCase)) {
        Remove-Item -LiteralPath $resolvedClasses -Recurse -Force -ErrorAction SilentlyContinue
    }
}
