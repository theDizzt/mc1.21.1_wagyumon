$ErrorActionPreference = 'Stop'
$root = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..'))
$server = Join-Path $root 'Cobblemon_1211'
$stage = Join-Path $root 'build\server-upgrade-1.8.4'
$log = Get-Content -LiteralPath (Join-Path $stage 'logs\latest.log') -Raw
if ($log -notmatch 'Done \([\d.]+s\)!') { throw 'Staged server has not completed startup.' }
$backup = Join-Path $server ('backups\upgrade-1.8.4-' + (Get-Date -Format 'yyyyMMdd-HHmmss'))
$mods = Join-Path $server 'mods'
$pending = Join-Path $server 'mods-upgrade-pending'
# Validate every directory involved in a recursive move before making changes.
foreach ($path in @($server, $mods, $pending, $backup)) {
    $resolved = [IO.Path]::GetFullPath($path)
    if ($resolved -ne $server -and -not $resolved.StartsWith($server + '\', [StringComparison]::OrdinalIgnoreCase)) { throw "Path escaped server: $path" }
    if ((Test-Path -LiteralPath $path) -and ((Get-Item -LiteralPath $path).Attributes -band [IO.FileAttributes]::ReparsePoint)) { throw "Link not supported: $path" }
}
if (Test-Path -LiteralPath $pending) { throw 'Pending upgrade already exists.' }
New-Item -ItemType Directory -Path $backup | Out-Null
Copy-Item -LiteralPath (Join-Path $server 'fabric-server-launch.jar') -Destination $backup
Copy-Item -LiteralPath (Join-Path $stage 'mods') -Destination $pending -Recurse
# New loader dependencies use versioned paths. Existing library files stay intact.
foreach ($file in Get-ChildItem -LiteralPath (Join-Path $stage 'libraries') -Recurse -File) {
    $relative = $file.FullName.Substring((Join-Path $stage 'libraries').Length + 1)
    $target = Join-Path (Join-Path $server 'libraries') $relative
    if (-not (Test-Path -LiteralPath $target)) {
        New-Item -ItemType Directory -Path ([IO.Path]::GetDirectoryName($target)) -Force | Out-Null
        Copy-Item -LiteralPath $file.FullName -Destination $target
    }
}
Move-Item -LiteralPath $mods -Destination (Join-Path $backup 'mods')
try {
    Move-Item -LiteralPath $pending -Destination $mods
    Copy-Item -LiteralPath (Join-Path $stage 'fabric-server-launch.jar') -Destination $server -Force
} catch {
    if (Test-Path -LiteralPath $mods) { Move-Item -LiteralPath $mods -Destination (Join-Path $backup 'failed-new-mods') }
    Move-Item -LiteralPath (Join-Path $backup 'mods') -Destination $mods
    Copy-Item -LiteralPath (Join-Path $backup 'fabric-server-launch.jar') -Destination $server -Force
    throw
}
Copy-Item -LiteralPath (Join-Path $stage 'logs\latest.log') -Destination (Join-Path $backup 'validation.log')
$report = @(
    'Cobblemon 1.8.4 / Fabric Loader 0.20.1 server upgrade',
    "Backup: $backup",
    'Validation: isolated world reached Done; production world/config were not loaded or changed.',
    'Preserved server-only mods: Raid Dens, Mc2Discord, Cobblemon UI Tweaks.',
    'Disabled: CobblemonExtras 1.5.0 (bundled Kotlin conflicts with Kotlin 2.5.0). Original is in backup/mods.',
    'Replaced: Team Preview 1.0.0 -> Battle Showdown 1.1.0.',
    'Excluded client-only Axiom Korean Support; deduplicated Fabric Language Kotlin.',
    'Validation still logs addon spawn-preset/dex warnings. Discord credentials were deliberately not copied for validation.',
    'Rollback (server stopped): move current mods aside, restore backup/mods and backup/fabric-server-launch.jar.',
    '',
    'Installed JARs:'
)
$report += Get-ChildItem -LiteralPath $mods -Filter '*.jar' -File | Sort-Object Name | ForEach-Object { $_.Name }
$report | Set-Content -LiteralPath (Join-Path $server 'upgrade-1.8.4.txt') -Encoding UTF8
Write-Output "Installed $(@(Get-ChildItem -LiteralPath $mods -Filter '*.jar').Count) JARs. Backup: $backup"
