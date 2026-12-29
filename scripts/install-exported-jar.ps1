param(
    [string]$ConfigPath = (Join-Path $PSScriptRoot '..\export-paths.json'),
    [string]$JarPath,
    [switch]$WhatIf,
    # Wait until a running server/client releases the old JARs instead of failing immediately.
    [switch]$WaitForUnlock
)
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.IO.Compression.FileSystem

function Assert-RegularPath($Item) {
    if ($Item.Attributes -band [IO.FileAttributes]::ReparsePoint) {
        throw "Links are not supported for deployment: $($Item.FullName)"
    }
}
function Test-WagyumonJar([string]$Path) {
    $zip = [IO.Compression.ZipFile]::OpenRead($Path)
    try {
        $entry = $zip.GetEntry('fabric.mod.json')
        if ($null -eq $entry) { return $false }
        $reader = New-Object IO.StreamReader($entry.Open())
        try { return ($reader.ReadToEnd() | ConvertFrom-Json).id -eq 'wagyumon' }
        catch { return $false }
        finally { $reader.Dispose() }
    } finally { $zip.Dispose() }
}

function Remove-PreviousWagyumonBackups([string]$Root, [string]$Keep) {
    Assert-RegularPath (Get-Item -LiteralPath $Root -Force)
    foreach ($dir in Get-ChildItem -LiteralPath $Root -Directory -Force) {
        if ($dir.Name -eq $Keep -or $dir.Name -notmatch '^[0-9a-f]{32}$' -or $dir.Parent.FullName -ne $Root) { continue }
        Assert-RegularPath $dir
        foreach ($file in Get-ChildItem -LiteralPath $dir.FullName -File -Force) {
            if ($file.DirectoryName -ne $dir.FullName -or $file.Name -notmatch '^wagyumon[_-].*\.jar$') { continue }
            Assert-RegularPath $file
            if (Test-WagyumonJar $file.FullName) { Remove-Item -LiteralPath $file.FullName }
        }
        if (!(Get-ChildItem -LiteralPath $dir.FullName -Force)) {
            [IO.Directory]::Delete($dir.FullName, $false)
        }
    }
}

function Get-Sha256([string]$Path) {
    # .NET instead of Get-FileHash: that cmdlet fails to autoload when Windows PowerShell is
    # started from a PowerShell 7 terminal (inherited PSModulePath).
    $sha = [Security.Cryptography.SHA256]::Create()
    $stream = [IO.File]::OpenRead($Path)
    try { return [BitConverter]::ToString($sha.ComputeHash($stream)) -replace '-', '' }
    finally { $stream.Dispose(); $sha.Dispose() }
}
function Test-FileLocked([string]$Path) {
    # A running Minecraft client/server keeps its mod JARs open, so Windows refuses to delete them.
    try { [IO.File]::Open($Path, 'Open', 'ReadWrite', 'None').Dispose(); return $false }
    catch [IO.FileNotFoundException] { return $false }
    catch { return $true }
}

try {
    if (-not (Test-Path -LiteralPath $ConfigPath)) {
        Write-Host 'No export-paths.json: installation skipped. Copy export-paths.example.json to configure it.'
        exit 0
    }
    $config = Get-Content -LiteralPath $ConfigPath -Raw -Encoding UTF8 | ConvertFrom-Json
    $dist = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..\dist'))
    if ([string]::IsNullOrWhiteSpace($JarPath)) {
        $name = (Get-Content -LiteralPath (Join-Path $dist 'latest-export.txt') -Raw -Encoding UTF8).Trim()
        $source = Join-Path $dist $name
    } else {
        $source = (Get-Item -LiteralPath $JarPath).FullName
        $name = [IO.Path]::GetFileName($source)
    }
    if ($name -notmatch '^wagyumon_1\.21\.1_u\d+_\d+\.jar$') { throw 'Invalid latest-export.txt artifact name.' }
    if (-not (Test-WagyumonJar $source)) { throw "Export is not a Wagyumon mod: $source" }
    $hash = Get-Sha256 $source
    $plans = @()
    $seen = @{}
    # Resolve every destination before changing any files. Blank paths disable that destination.
    foreach ($path in @($config.serverMods, $config.instanceMods)) {
        if ([string]::IsNullOrWhiteSpace($path)) { continue }
        if (-not [IO.Path]::IsPathRooted($path)) { throw "Use an absolute mods directory: $path" }
        $directory = Get-Item -LiteralPath $path
        Assert-RegularPath $directory
        if (-not $directory.PSIsContainer -or $directory.Name -ne 'mods') { throw "Expected an existing mods directory: $path" }
        $target = $directory.FullName
        if ($seen.ContainsKey($target)) { continue }
        $seen[$target] = $true
        $old = @()
        foreach ($file in @(Get-ChildItem -LiteralPath $target -File -Filter '*.jar')) {
            if ($file.Name -notmatch '^wagyumon[_-].*\.jar$') { continue }
            Assert-RegularPath $file
            if (Test-WagyumonJar $file.FullName) { $old += $file }
        }
        $destination = Join-Path $target $name
        if ((Test-Path -LiteralPath $destination) -and $destination -notin @($old.FullName)) {
            throw "Destination exists but is not a recognized Wagyumon JAR: $destination"
        }
        $plans += [pscustomobject]@{ Target=$target; Old=$old; Destination=$destination; Server=($path -eq $config.serverMods) }
    }
    # Check every destination for locked JARs before touching any of them, so the server and
    # client never end up on different versions because only one of them could be replaced.
    $lockedNow = { @($plans | ForEach-Object { $_.Old } | Where-Object { Test-FileLocked $_.FullName } | ForEach-Object { $_.FullName }) }
    $locked = & $lockedNow
    if ($locked.Count -gt 0 -and -not $WhatIf) {
        if (-not $WaitForUnlock) {
            throw ("Close Minecraft and the server first. JARs in use:`n  " + ($locked -join "`n  "))
        }
        Write-Host 'Waiting: close Minecraft and the server (Ctrl+C to cancel). JARs in use:'
        $locked | ForEach-Object { Write-Host "  $_" }
        while ($locked.Count -gt 0) { Start-Sleep -Seconds 1; $locked = & $lockedNow }
        Start-Sleep -Milliseconds 500
        Write-Host 'Released. Installing.'
    }
    foreach ($plan in $plans) {
        Write-Host "Install $name -> $($plan.Target) (replace $($plan.Old.Count) Wagyumon JARs)"
        if ($WhatIf) { continue }
        # Sign textures are generated on the server. Keep operator-supplied fonts intact.
        $fontSource = Join-Path $dist 'config\wagyumon\fonts'
        if ($plan.Server -and [string]::IsNullOrWhiteSpace($JarPath) -and (Test-Path -LiteralPath $fontSource)) {
            Assert-RegularPath (Get-Item -LiteralPath $fontSource)
            $fontTarget = Split-Path -Parent $plan.Target
            foreach ($part in @('config', 'wagyumon', 'fonts')) {
                $fontTarget = Join-Path $fontTarget $part
                if (!(Test-Path -LiteralPath $fontTarget)) { [IO.Directory]::CreateDirectory($fontTarget) | Out-Null }
                Assert-RegularPath (Get-Item -LiteralPath $fontTarget)
            }
            foreach ($font in Get-ChildItem -LiteralPath $fontSource -File) {
                if ($font.Extension -notin '.ttf', '.otf' -and $font.Name -notin 'LICENSE', 'WAGYUMON-FONT-LICENSES.txt') { continue }
                Assert-RegularPath $font
                $dest = Join-Path $fontTarget $font.Name
                if ($font.Name -eq 'WAGYUMON-FONT-LICENSES.txt') {
                    if (Test-Path -LiteralPath $dest) { Assert-RegularPath (Get-Item -LiteralPath $dest) }
                    [IO.File]::Copy($font.FullName, $dest, $true)
                    continue
                }
                $legacy = Join-Path (Split-Path -Parent $fontTarget) ('signboards\fonts\' + $font.Name)
                if (!(Test-Path -LiteralPath $dest) -and !(Test-Path -LiteralPath $legacy)) {
                    [IO.File]::Copy($font.FullName, $dest, $false)
                }
            }
        }
        $token = [Guid]::NewGuid().ToString('N')
        $stage = Join-Path $plan.Target ".wagyumon-$token.tmp"
        $backupRoot = Join-Path $plan.Target '.wagyumon-backups'
        if (Test-Path -LiteralPath $backupRoot) { Assert-RegularPath (Get-Item -LiteralPath $backupRoot) }
        $backup = Join-Path $backupRoot $token
        $removed = @()
        $installed = $false
        try {
            Copy-Item -LiteralPath $source -Destination $stage
            if ((Get-Sha256 $stage) -ne $hash) { throw 'Staged JAR checksum mismatch.' }
            if ($plan.Old.Count -gt 0) { New-Item -ItemType Directory -Path $backup -Force | Out-Null }
            foreach ($file in $plan.Old) { Copy-Item -LiteralPath $file.FullName -Destination (Join-Path $backup $file.Name) }
            foreach ($file in $plan.Old) {
                # Enumerated direct children only; never recursively remove a directory.
                if ([IO.Path]::GetDirectoryName($file.FullName) -ne $plan.Target) { throw 'Old JAR escaped the mods directory.' }
                Remove-Item -LiteralPath $file.FullName
                $removed += $file
            }
            Move-Item -LiteralPath $stage -Destination $plan.Destination
            $installed = $true
            Write-Host "Installed."
        } catch {
            $failure = $_
            if ($installed) { Remove-Item -LiteralPath $plan.Destination }
            foreach ($file in $removed) { Copy-Item -LiteralPath (Join-Path $backup $file.Name) -Destination $file.FullName -Force }
            throw $failure
        } finally {
            if (Test-Path -LiteralPath $stage) { Remove-Item -LiteralPath $stage }
        }
        # Prune only after a successful replacement, outside the rollback handler.
        if ($installed -and $plan.Old.Count -gt 0) {
            Write-Host "Keeping the previous installation in $backup"
            try { Remove-PreviousWagyumonBackups $backupRoot $token }
            catch { Write-Warning "Could not prune older Wagyumon backups: $_" }
        }
    }
} catch {
    Write-Error $_ -ErrorAction Continue
    exit 1
}
