# Builds the Railway Administration block's assets from design/railway_admin/spec.json:
#   src/main/resources/assets/railwaylink/models/block/railway_admin.json   (Forge block model)
#   src/main/resources/assets/railwaylink/textures/block/railway_admin.png  (16x16 palette, 4x4 swatches of 4 px)
#   design/railway_admin/preview.html                                       (self-contained 3D preview of the same elements)
# Original work for RailwayLink; no third-party models or textures. Run from the repo root: pwsh tools/build_admin_block.ps1
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Drawing
$root = Split-Path $PSScriptRoot -Parent
$spec = Get-Content (Join-Path $root 'design/railway_admin/spec.json') -Raw | ConvertFrom-Json

# --- texture: 16 swatches in a 4x4 grid, 4 px each; element faces sample the middle of their swatch -------------------
$texDir = Join-Path $root 'src/main/resources/assets/railwaylink/textures/block'
$modelDir = Join-Path $root 'src/main/resources/assets/railwaylink/models/block'
New-Item -ItemType Directory -Force $texDir, $modelDir | Out-Null
$bmp = New-Object System.Drawing.Bitmap 16, 16
for ($i = 0; $i -lt 16; $i++) {
    $col = [System.Drawing.ColorTranslator]::FromHtml($spec.palette[$i][1])
    $cx = ($i % 4) * 4; $cy = [math]::Floor($i / 4) * 4
    for ($x = 0; $x -lt 4; $x++) { for ($y = 0; $y -lt 4; $y++) { $bmp.SetPixel($cx + $x, $cy + $y, $col) } }
}
$bmp.Save((Join-Path $texDir 'railway_admin.png'), [System.Drawing.Imaging.ImageFormat]::Png)
$bmp.Dispose()

# --- model --------------------------------------------------------------------------------------------------------------
$elements = foreach ($e in $spec.elements) {
    $cx = ($e.c % 4) * 4; $cy = [math]::Floor($e.c / 4) * 4
    $uv = @(($cx + 1), ($cy + 1), ($cx + 3), ($cy + 3))
    $face = [ordered]@{ uv = $uv; texture = '#0' }
    [ordered]@{
        name = $e.n; from = @($e.from); to = @($e.to)
        faces = [ordered]@{ north = $face; east = $face; south = $face; west = $face; up = $face; down = $face }
    }
}
$model = [ordered]@{
    credit = 'Original design for RailwayLink (design/railway_admin/spec.json)'
    textures = [ordered]@{ '0' = 'railwaylink:block/railway_admin'; particle = 'railwaylink:block/railway_admin' }
    display = [ordered]@{
        gui = [ordered]@{ rotation = @(30, 225, 0); translation = @(0, -1, 0); scale = @(0.62, 0.62, 0.62) }
        ground = [ordered]@{ scale = @(0.4, 0.4, 0.4) }
        fixed = [ordered]@{ rotation = @(0, 180, 0); scale = @(0.5, 0.5, 0.5) }
        thirdperson_righthand = [ordered]@{ scale = @(0.3, 0.3, 0.3) }
        firstperson_righthand = [ordered]@{ rotation = @(0, 45, 0); scale = @(0.35, 0.35, 0.35) }
    }
    elements = @($elements)
}
($model | ConvertTo-Json -Depth 12) | Set-Content -Encoding utf8 (Join-Path $modelDir 'railway_admin.json')

# --- preview page (same elements, painter's-algorithm cuboid renderer, drag to orbit) ---------------------------------
$data = @{ palette = @($spec.palette | ForEach-Object { $_[1] }); elements = @($spec.elements | ForEach-Object { @{ n = $_.n; c = $_.c; f = $_.from; t = $_.to } }) } | ConvertTo-Json -Depth 6 -Compress
$html = (Get-Content (Join-Path $PSScriptRoot 'preview_template.html') -Raw).Replace('/*SPEC*/null', $data)
Set-Content -Encoding utf8 (Join-Path $root 'design/railway_admin/preview.html') $html
Write-Host "railway_admin: $($spec.elements.Count) elements written"
