# Purple display case with gold trim and eight colored badge slots.
Add-Type -AssemblyName System.Drawing
$textureRoot = Join-Path $PSScriptRoot '../src/client/resources/assets/wagyumon/textures/item'
[IO.Directory]::CreateDirectory($textureRoot) | Out-Null
$bitmap = New-Object Drawing.Bitmap 32,32
function Fill-BadgeRect([int]$x, [int]$y, [int]$w, [int]$h, [string]$hex) {
    $color = [Drawing.ColorTranslator]::FromHtml($hex)
    for ($py = $y; $py -lt $y + $h; $py++) {
        for ($px = $x; $px -lt $x + $w; $px++) { $bitmap.SetPixel($px, $py, $color) }
    }
}
try {
    Fill-BadgeRect 3 6 26 22 '#171722'
    Fill-BadgeRect 5 4 22 26 '#171722'
    Fill-BadgeRect 4 7 24 20 '#D9B66E'
    Fill-BadgeRect 6 5 20 24 '#D9B66E'
    Fill-BadgeRect 6 8 20 17 '#4A3A5D'
    Fill-BadgeRect 7 7 18 2 '#796186'
    Fill-BadgeRect 6 25 20 2 '#8A6139'
    Fill-BadgeRect 3 15 3 4 '#F2DB9F'
    Fill-BadgeRect 26 15 3 4 '#F2DB9F'
    $colors = @('#A5A9B3','#59B9F2','#F1D75E','#6FC47C','#D887BD','#F29D50','#91DDE7','#B292E6')
    for ($index = 0; $index -lt 8; $index++) {
        $bx = 8 + ($index % 4) * 4
        $by = 11 + [int][Math]::Floor($index / 4) * 8
        Fill-BadgeRect $bx $by 3 4 '#252333'
        Fill-BadgeRect $bx ($by + 1) 3 2 $colors[$index]
        Fill-BadgeRect ($bx + 1) $by 1 4 $colors[$index]
        Fill-BadgeRect ($bx + 1) ($by + 1) 1 1 '#FFF4D2'
    }
    $bitmap.Save((Join-Path $textureRoot 'badge_case.png'), [Drawing.Imaging.ImageFormat]::Png)
} finally { $bitmap.Dispose() }
