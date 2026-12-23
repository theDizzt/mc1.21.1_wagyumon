# Run in the interactive parent host, before starting the piped installer.
function Read-ExportAnswer([string]$Prompt) {
    try { return ([string](Read-Host $Prompt)).Trim() } catch { return '' }
}

function Resolve-ExportDestinations([string]$ConfigPath, [string]$ProjectRoot) {
    if (!(Test-Path -LiteralPath $ConfigPath -PathType Leaf)) { return $false }
    $config = Get-Content -LiteralPath $ConfigPath -Raw -Encoding UTF8 | ConvertFrom-Json
    $missing = @()
    foreach ($key in 'serverMods','instanceMods') {
        $path = $config.$key
        if ([string]::IsNullOrWhiteSpace($path)) { continue }
        if (![IO.Path]::IsPathRooted($path) -or !(Test-Path -LiteralPath $path -PathType Container -ErrorAction SilentlyContinue)) {
            Write-Host "       Missing $key - $path" -ForegroundColor Yellow
            $missing += $key
        }
    }
    if (!$missing.Count) { return !([string]::IsNullOrWhiteSpace($config.serverMods) -and [string]::IsNullOrWhiteSpace($config.instanceMods)) }

    $answer = Read-ExportAnswer 'mods 폴더를 다시 탐색할까요? [y/N] (Enter = dist에만 빌드)'
    if ($answer -notin @('y','yes','예','네','ㅇ')) { return $false }

    foreach ($key in $missing) {
        $roots = @()
        if ($key -eq 'instanceMods') {
            $roots += Join-Path $env:APPDATA 'PrismLauncher\instances'
            if ($config.$key -match '^(.*[\\/]instances)[\\/]') { $roots += $Matches[1] }
            $suffixes = @('minecraft\mods','.minecraft\mods')
        } else {
            $roots += $ProjectRoot
            $suffixes = @('mods')
        }
        $choices = @(foreach ($base in ($roots | Sort-Object -Unique)) {
            foreach ($folder in Get-ChildItem -LiteralPath $base -Directory -Force -ErrorAction SilentlyContinue) {
                if ($folder.Attributes -band [IO.FileAttributes]::ReparsePoint) { continue }
                foreach ($suffix in $suffixes) {
                    $candidate = Join-Path $folder.FullName $suffix
                    if (Test-Path -LiteralPath $candidate -PathType Container -ErrorAction SilentlyContinue) { $candidate }
                }
            }
        })
        Write-Host "       $key"
        for ($i=0; $i -lt $choices.Count; $i++) { Write-Host "       [$($i+1)] $($choices[$i])" }
        while ($true) {
            $inputPath = (Read-ExportAnswer '번호 또는 mods 폴더 절대 경로를 입력하세요 (Enter = 설치 생략)').Trim('"')
            if (!$inputPath) { return $false }
            $index = 0
            if ([int]::TryParse($inputPath, [ref]$index) -and $index -ge 1 -and $index -le $choices.Count) {
                $inputPath = $choices[$index-1]
            }
            $item = Get-Item -LiteralPath $inputPath -ErrorAction SilentlyContinue
            if ([IO.Path]::IsPathRooted($inputPath) -and $item.PSIsContainer -and $item.Name -eq 'mods' -and
                !($item.Attributes -band [IO.FileAttributes]::ReparsePoint)) {
                $config.$key = $item.FullName
                break
            }
            Write-Host '       Select an existing mods directory.' -ForegroundColor Yellow
        }
    }
    $config | ConvertTo-Json -Depth 10 | Set-Content -LiteralPath $ConfigPath -Encoding UTF8
    return $true
}
