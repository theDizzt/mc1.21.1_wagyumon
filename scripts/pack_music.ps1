# Build a client-side preload archive without copying server settings.
param([string]$ConfigDir = "$PSScriptRoot/../Cobblemon_1211/config/wagyumon",
      [string]$Output = "$PSScriptRoot/../dist/wagyumon-music-preload.zip")
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.IO.Compression.FileSystem
$tracks = (Get-Content -Raw -Encoding UTF8 -LiteralPath (Join-Path $ConfigDir 'music.json') | ConvertFrom-Json).tracks
$names = @($tracks | ForEach-Object { $_.file; $_.introFile } | Where-Object { $_ } | Sort-Object -Unique)
if (!$names.Count) { throw 'No OGG files configured' }
$files = @{}
foreach ($name in $names) {
    if ($name -cnotmatch '^[a-zA-Z0-9_-]{1,96}\.ogg$') { throw $name }
    $source = Get-Item -LiteralPath (Join-Path $ConfigDir "music/$name")
    if ($source.Length -gt 32MB -or $source.Length -lt 4 -or ($source.Attributes -band [IO.FileAttributes]::ReparsePoint)) { throw $name }
    $hash = (Get-FileHash -LiteralPath $source.FullName -Algorithm SHA256).Hash.ToLowerInvariant()
    $files[$hash] = $source.FullName
}
$Output = [IO.Path]::GetFullPath($Output)
[void][IO.Directory]::CreateDirectory([IO.Path]::GetDirectoryName($Output))
$tmp = "$Output.$([guid]::NewGuid()).tmp"
$zip = [IO.Compression.ZipFile]::Open($tmp, 'Create')
try {
    foreach ($hash in ($files.Keys | Sort-Object)) {
        [void][IO.Compression.ZipFileExtensions]::CreateEntryFromFile($zip, $files[$hash],
            "config/wagyumon/preload/music/$hash.ogg", [IO.Compression.CompressionLevel]::NoCompression)
    }
} finally { $zip.Dispose() }
$zip = [IO.Compression.ZipFile]::OpenRead($tmp)
try {
    if ($zip.Entries.Count -ne $files.Count) { throw 'Wrong entry count' }
    foreach ($entry in $zip.Entries) {
        $stream = $entry.Open()
        try { $actual = (Get-FileHash -InputStream $stream -Algorithm SHA256).Hash.ToLowerInvariant() }
        finally { $stream.Dispose() }
        if ($entry.Name -cne "$actual.ogg") { throw $entry.Name }
    }
} finally { $zip.Dispose() }
if ([IO.File]::Exists($Output)) { [IO.File]::Replace($tmp, $Output, "$Output.bak") }
else { [IO.File]::Move($tmp, $Output) }
Write-Output "$($files.Count) verified files in $Output"
