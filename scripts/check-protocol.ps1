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
$classes = Join-Path $work "classes"
$runDirectory = Join-Path $work "run-$PID"
$safeWork = [IO.Path]::GetFullPath($work).TrimEnd([IO.Path]::DirectorySeparatorChar) + [IO.Path]::DirectorySeparatorChar
$safeClasses = [IO.Path]::GetFullPath($runDirectory)
if (-not $safeClasses.StartsWith($safeWork, [StringComparison]::OrdinalIgnoreCase)) { throw "Refusing cleanup outside .tools/protocol: $safeClasses" }
New-Item -ItemType Directory -Path $work -Force | Out-Null
New-Item -ItemType Directory -Path $classes -Force | Out-Null
New-Item -ItemType Directory -Path $runDirectory -Force | Out-Null
Push-Location $runDirectory
try {
    $javaRoot = Join-Path $repo ".tools\jdk-25.0.5+8\bin"
    $merged = Join-Path $env:USERPROFILE ".gradle\caches\fabric-loom\26.3\minecraft-merged.jar"
    if (!(Test-Path -LiteralPath $merged -PathType Leaf)) { throw "26.3 minecraft-merged.jar not found in the Gradle Loom cache" }
    $deps = (Get-ChildItem (Join-Path $repo "server\libraries") -Filter "*.jar" -Recurse | ForEach-Object FullName) -join ";"
    $cp = "$merged;$deps"
    $source = Join-Path $PSScriptRoot "java\ProtocolProbe.java"
    $fingerprint = (Get-FileHash -LiteralPath $source).Hash + ':' + (Get-Item -LiteralPath $merged).LastWriteTimeUtc.Ticks
    $stamp = Join-Path $classes 'source.hash'
    $compilerLock = [Threading.Mutex]::new($false, 'Local\Govnoshevanie2ProtocolCompiler')
    $ownsCompiler = $false
    try {
        $ownsCompiler = $compilerLock.WaitOne(120000)
        if (!$ownsCompiler) { throw 'Protocol compiler lock timed out' }
        if (!(Test-Path (Join-Path $classes 'ProtocolProbe.class')) -or !(Test-Path $stamp) -or (Get-Content $stamp -Raw) -ne $fingerprint) {
            & (Join-Path $javaRoot "javac.exe") -J-Xmx256m -encoding UTF-8 -cp $cp -d $classes $source
            if ($LASTEXITCODE -ne 0) { throw "ProtocolProbe compilation failed ($LASTEXITCODE)" }
            Set-Content -LiteralPath $stamp -Value $fingerprint -Encoding ASCII -NoNewline
        }
    } finally {
        if ($ownsCompiler) { $compilerLock.ReleaseMutex() }
        $compilerLock.Dispose()
    }
    $probeJavaArgs = @("-Xms64m", "-Xmx512m", "--sun-misc-unsafe-memory-access=allow", "-Dlog4j2.disableJmx=true", "-cp", "$classes;$cp", "ProtocolProbe", $HostName, "$Port", "$Seconds", $Name) + $Expected
    & (Join-Path $javaRoot "java.exe") @probeJavaArgs
    if ($LASTEXITCODE -ne 0) { throw "ProtocolProbe failed ($LASTEXITCODE)" }
}
finally {
    Pop-Location
    $resolvedClasses = (Resolve-Path -LiteralPath $runDirectory -ErrorAction SilentlyContinue).Path
    if ($resolvedClasses -and [IO.Path]::GetFullPath($resolvedClasses).StartsWith($safeWork, [StringComparison]::OrdinalIgnoreCase)) {
        Remove-Item -LiteralPath $resolvedClasses -Recurse -Force -ErrorAction SilentlyContinue
    }
}
