param([Parameter(Mandatory)][string]$Pack)
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.IO.Compression.FileSystem
$path = (Resolve-Path -LiteralPath $Pack).Path
$name = 'shaders/program/gbuffers_water.glsl'
$anchor = 'Fog(albedo.rgb, viewPos);'
$marker = '// Wagyumon: amethyst marsh water'
$effect = @'
// Wagyumon: amethyst marsh water
        #ifdef OVERWORLD
        if (water > 0.5) {
            // Match the E6C834 biome tint before BSL replaces it. Ratios ignore face shading.
            vec2 tint = color.gb / max(color.r, 0.001);
            float marsh = 1.0 - smoothstep(0.035, 0.24, distance(tint, vec2(200.0, 52.0) / 230.0));
            if (marsh > 0.0) {
                // Keep reflections and ripples, but emit even in total darkness.
                float ripple = texture2D(texture, texCoord).r;
                vec3 glow = vec3(1.0, 0.78, 0.035) * (0.85 + 0.65 * ripple);
                albedo.rgb = mix(albedo.rgb, albedo.rgb * 0.28 + glow, marsh);
                albedo.a = mix(albedo.a, max(albedo.a, 0.76), marsh);
            }
        }
        #endif
        Fog(albedo.rgb, viewPos);
'@
function ReadWaterSource($archive) {
    $reader = [IO.StreamReader]::new($archive.GetEntry($name).Open())
    try { $reader.ReadToEnd() } finally { $reader.Dispose() }
}
$original = [IO.Compression.ZipFile]::OpenRead($path)
try {
    $source = ReadWaterSource $original
    if ($source.Contains($marker)) { return }
    if ($source.IndexOf($anchor) -lt 0 -or $source.IndexOf($anchor) -ne $source.LastIndexOf($anchor)) {
        throw 'Unexpected BSL water shader'
    }
    $count = $original.Entries.Count
} finally { $original.Dispose() }
$temp = "$path.$([guid]::NewGuid()).tmp"
$backup = Join-Path (Split-Path (Split-Path $path)) 'BSL_Wagyumon_before_marsh.zip'
if (Test-Path -LiteralPath $backup) { throw "Backup already exists: $backup" }
[IO.File]::Copy($path, $temp)
$archive = [IO.Compression.ZipFile]::Open($temp, [IO.Compression.ZipArchiveMode]::Update)
try {
    $stream = $archive.GetEntry($name).Open()
    $stream.SetLength(0)
    $writer = [IO.StreamWriter]::new($stream, [Text.UTF8Encoding]::new($false))
    try { $writer.Write($source.Replace($anchor, $effect)) } finally { $writer.Dispose() }
} finally { $archive.Dispose() }
$check = [IO.Compression.ZipFile]::OpenRead($temp)
try {
    if ($check.Entries.Count -ne $count -or (ReadWaterSource $check) -cne $source.Replace($anchor, $effect)) {
        throw 'Shader verification failed'
    }
} finally { $check.Dispose() }
[IO.File]::Replace($temp, $path, $backup)
