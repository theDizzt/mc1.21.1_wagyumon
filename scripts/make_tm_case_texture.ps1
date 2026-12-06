# Pixel-art case with silver clasp and a CD emblem; no external assets required.
Add-Type -AssemblyName System.Drawing
$textureRoot = Join-Path $PSScriptRoot '../src/client/resources/assets/wagyumon/textures/item'
[IO.Directory]::CreateDirectory($textureRoot) | Out-Null
$bitmap = New-Object Drawing.Bitmap 32,32
function Fill-CaseRect([int]$x, [int]$y, [int]$w, [int]$h, [string]$hex) {
    $color = [Drawing.ColorTranslator]::FromHtml($hex)
    for ($py = $y; $py -lt $y + $h; $py++) {
        for ($px = $x; $px -lt $x + $w; $px++) { $bitmap.SetPixel($px, $py, $color) }
    }
}
try {
    Fill-CaseRect 8 2 16 5 '#172734'
    Fill-CaseRect 10 3 12 3 '#B8D1DA'
    Fill-CaseRect 12 4 8 3 '#172734'
    Fill-CaseRect 3 7 26 22 '#172734'
    Fill-CaseRect 5 6 22 24 '#172734'
    Fill-CaseRect 5 8 22 19 '#368B7C'
    Fill-CaseRect 6 8 20 2 '#7ED8B9'
    Fill-CaseRect 5 26 22 2 '#235E60'
    Fill-CaseRect 6 10 2 16 '#4CAF94'
    Fill-CaseRect 25 10 2 16 '#286B66'
    Fill-CaseRect 3 18 26 2 '#172734'
    Fill-CaseRect 23 16 4 6 '#172734'
    Fill-CaseRect 24 17 2 4 '#DCE6DD'
    for ($y = 11; $y -lt 25; $y++) {
        for ($x = 9; $x -lt 23; $x++) {
            $r = [Math]::Sqrt(($x - 15.5)*($x - 15.5) + ($y - 17.5)*($y - 17.5))
            if ($r -le 6.5) {
                $hex = if ($r -lt 1.7) { '#172734' } elseif ($r -lt 2.7) { '#A2B7C3' } elseif ($x + $y -lt 33) { '#F5E7A5' } else { '#CFB75F' }
                $bitmap.SetPixel($x, $y, [Drawing.ColorTranslator]::FromHtml($hex))
            }
        }
    }
    $bitmap.Save((Join-Path $textureRoot 'tm_case.png'), [Drawing.Imaging.ImageFormat]::Png)
} finally { $bitmap.Dispose() }
