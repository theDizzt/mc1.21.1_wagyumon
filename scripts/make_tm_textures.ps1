# Reproducible 32px CD sprite: tinted disc body plus untinted silver rings.
Add-Type -AssemblyName System.Drawing
$textureRoot = Join-Path $PSScriptRoot '../src/client/resources/assets/wagyumon/textures/item'
[IO.Directory]::CreateDirectory($textureRoot) | Out-Null
$body = New-Object Drawing.Bitmap 32,32
$detail = New-Object Drawing.Bitmap 32,32
try {
    for ($y = 0; $y -lt 32; $y++) {
        for ($x = 0; $x -lt 32; $x++) {
            $dx = $x - 15.5; $dy = $y - 15.5
            $r = [Math]::Sqrt($dx * $dx + $dy * $dy)
            if ($r -gt 14.5 -or $r -lt 2.5) { continue }
            if ($r -ge 13.5 -or $r -le 4.5) {
                $shade = if ($dx + $dy -lt 0) { 230 } else { 135 }
                $detail.SetPixel($x, $y, [Drawing.Color]::FromArgb(255, $shade, $shade, [Math]::Min(255, $shade + 10)))
            } else {
                $shade = if ($dx + $dy -lt -5) { 255 } elseif ($dx + $dy -gt 8) { 155 } else { 215 }
                $body.SetPixel($x, $y, [Drawing.Color]::FromArgb(255, $shade, $shade, $shade))
                if (($x -ge 8 -and $x -le 10 -and $y -ge 7 -and $y -le 12) -or ($r -gt 10 -and $r -lt 10.7 -and $dx -gt 0 -and $dy -gt 0)) {
                    $detail.SetPixel($x, $y, [Drawing.Color]::FromArgb(100, 255, 255, 255))
                }
            }
        }
    }
    $body.Save((Join-Path $textureRoot 'tm_disc.png'), [Drawing.Imaging.ImageFormat]::Png)
    $detail.Save((Join-Path $textureRoot 'tm_disc_detail.png'), [Drawing.Imaging.ImageFormat]::Png)
} finally { $body.Dispose(); $detail.Dispose() }
