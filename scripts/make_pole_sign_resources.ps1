$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Drawing
$root = Split-Path $PSScriptRoot -Parent
$assets = Join-Path $root 'src/client/resources/assets/wagyumon'
$data = Join-Path $root 'src/main/resources/data'
$utf8 = [System.Text.UTF8Encoding]::new($false)
function Write-Json($path, $value) {
    [IO.Directory]::CreateDirectory((Split-Path $path -Parent)) | Out-Null
    [IO.File]::WriteAllText($path, ($value | ConvertTo-Json -Depth 30) + "`n", $utf8)
}
function Box($from, $to, $texture) {
    $faces = @{}
    foreach ($face in @('north','south','east','west','up','down')) { $faces[$face] = @{texture=$texture} }
    return @{from=$from; to=$to; faces=$faces}
}
$variants = @{}
for ($part=0; $part -lt 5; $part++) {
    $variants["part=$part"] = @{model="wagyumon:block/pole_sign_$part"}
    $elements = @()
    if ($part -eq 0) {
        $elements += Box @(5,0,5) @(11,16,11) '#metal'
    } else {
        $elements += Box @(0.01,0.01,0.01) @(15.99,15.99,15.99) '#panel'
        # Narrow vertical frame; no horizontal seams interrupt the advertisement.
        foreach ($x in @(0,15.5)) {
            foreach ($z in @(0,15.5)) { $elements += Box @($x,0,$z) @(($x+0.5),16,($z+0.5)) '#metal' }
        }
        if ($part -eq 4) { $elements += Box @(0,15.8,0) @(16,16,16) '#metal' }
    }
    Write-Json "$assets/models/block/pole_sign_$part.json" @{
        textures=@{panel='minecraft:block/black_concrete'; metal='minecraft:block/polished_deepslate'; particle='minecraft:block/polished_deepslate'}
        elements=$elements
    }
}
Write-Json "$assets/blockstates/pole_sign.json" @{variants=$variants}
$itemParts = @((Box @(7,0,7) @(9,3.2,9) '#metal'), (Box @(6,3.2,6) @(10,12.8,10) '#banner'), (Box @(6,12.8,6) @(10,15.4,10) '#panel'), (Box @(6,15.4,6) @(10,16,10) '#metal'))
Write-Json "$assets/models/item/pole_sign.json" @{
    parent='minecraft:block/block'
    textures=@{panel='minecraft:block/black_concrete'; metal='minecraft:block/polished_deepslate'; banner='wagyumon:polesign/banner_1'; particle='minecraft:block/polished_deepslate'}
    elements=$itemParts
    display=@{gui=@{rotation=@(25,225,0); translation=@(0,0,0); scale=@(1,1,1)}; fixed=@{rotation=@(0,0,0); translation=@(0,0,0); scale=@(1,1,1)}}
}
Write-Json "$data/wagyumon/loot_table/blocks/pole_sign.json" @{
    type='minecraft:block'
    pools=@(@{rolls=1; conditions=@(@{condition='minecraft:block_state_property'; block='wagyumon:pole_sign'; properties=@{part='0'}}, @{condition='minecraft:survives_explosion'}); entries=@(@{type='minecraft:item'; name='wagyumon:pole_sign'})})
}
Write-Json "$data/minecraft/tags/block/mineable/pickaxe.json" @{replace=$false; values=@('wagyumon:pole_sign','wagyumon:sign_board')}

$signVariants = @{}
foreach ($direction in @('north','south','east','west')) { $signVariants["facing=$direction"] = @{model='wagyumon:block/sign_board'} }
Write-Json "$assets/blockstates/sign_board.json" @{variants=$signVariants}
Write-Json "$assets/models/block/sign_board.json" @{
    textures=@{metal='minecraft:block/polished_deepslate'; particle='minecraft:block/polished_deepslate'}
    elements=@((Box @(5,0,5) @(11,4,11) '#metal'))
}
Write-Json "$assets/models/item/sign_board.json" @{
    parent='minecraft:block/block'; textures=@{panel='minecraft:block/black_concrete'; letters='minecraft:block/quartz_block'; particle='minecraft:block/polished_deepslate'}
    elements=@((Box @(5,0,7) @(11,16,9) '#panel'),(Box @(6,10,9) @(10,14,10) '#letters'),(Box @(6,4,9) @(10,8,10) '#letters'))
}
Write-Json "$data/wagyumon/loot_table/blocks/sign_board.json" @{
    type='minecraft:block'; pools=@(@{rolls=1; conditions=@(@{condition='minecraft:survives_explosion'}); entries=@(@{type='minecraft:item';name='wagyumon:sign_board'})})
}
[IO.Directory]::CreateDirectory("$assets/textures/signboard") | Out-Null
$whitePixel = [Drawing.Bitmap]::new(1,1)
$whitePixel.SetPixel(0,0,[Drawing.Color]::White)
$whitePixel.Save("$assets/textures/signboard/white.png",[Drawing.Imaging.ImageFormat]::Png)
$whitePixel.Dispose()

# Simple original geometric posters; replace these PNGs in a resource pack for real advertisements.
[IO.Directory]::CreateDirectory("$assets/textures/polesign") | Out-Null
$posters = @(
    @{bg='#103D34'; accent='#C9F56A'; title='EXPLORE'; subtitle='THE WILD'; footer='YOUR NEXT ADVENTURE'; number='01'},
    @{bg='#16304F'; accent='#71D9F5'; title='POKE'; subtitle='MARKET'; footer='READY FOR THE JOURNEY'; number='02'},
    @{bg='#522A40'; accent='#FFB180'; title='BATTLE'; subtitle='CLUB'; footer='MAKE YOUR NEXT MOVE'; number='03'}
)
for ($i=0; $i -lt $posters.Count; $i++) {
    $p = $posters[$i]
    $bitmap = [Drawing.Bitmap]::new(256,768)
    $g = [Drawing.Graphics]::FromImage($bitmap)
    $g.SmoothingMode = [Drawing.Drawing2D.SmoothingMode]::AntiAlias
    $g.TextRenderingHint = [Drawing.Text.TextRenderingHint]::AntiAliasGridFit
    $g.Clear([Drawing.ColorTranslator]::FromHtml($p.bg))
    $accent = [Drawing.SolidBrush]::new([Drawing.ColorTranslator]::FromHtml($p.accent))
    $white = [Drawing.SolidBrush]::new([Drawing.Color]::FromArgb(245,247,234))
    $dark = [Drawing.SolidBrush]::new([Drawing.ColorTranslator]::FromHtml($p.bg))
    $pen = [Drawing.Pen]::new($accent, 3)
    $small = [Drawing.Font]::new('Arial',10,[Drawing.FontStyle]::Bold)
    $large = [Drawing.Font]::new('Arial',32,[Drawing.FontStyle]::Bold)
    $medium = [Drawing.Font]::new('Arial',23,[Drawing.FontStyle]::Bold)
    $g.DrawString('W A G Y U M O N',$small,$white,20,27)
    $g.DrawLine($pen,20,60,236,60)
    $g.DrawString($p.title,$large,$accent,16,93)
    $g.DrawString($p.subtitle,$medium,$white,19,145)
    $g.DrawString('DISCOVER / CONNECT / PLAY',$small,$white,20,204)
    for ($ring=0; $ring -lt 4; $ring++) {
        $offset = $ring * 21
        $g.DrawEllipse($pen,(-40+$offset),(285+$offset),(336-2*$offset),(336-2*$offset))
    }
    $g.FillEllipse($accent,49,374,158,158)
    $g.FillRectangle($dark,49,447,158,12)
    $g.FillEllipse($dark,100,425,56,56)
    $g.FillEllipse($white,111,436,34,34)
    $g.FillRectangle($accent,20,648,216,4)
    $g.DrawString($p.footer,$small,$white,20,675)
    $g.DrawString(('WILD ZONE / '+$p.number),$small,$accent,20,710)
    $bitmap.Save("$assets/textures/polesign/banner_$($i+1).png",[Drawing.Imaging.ImageFormat]::Png)
    foreach ($resource in @($g,$bitmap,$accent,$white,$dark,$pen,$small,$large,$medium)) { $resource.Dispose() }
}
