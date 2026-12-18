# Renders PNG previews of the railway_admin block from design/railway_admin/spec.json (same math as preview.html).
# Usage: pwsh tools/render_admin_block.ps1   -> design/railway_admin/preview_{three_quarter,front,back}.png
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Drawing
$root = Split-Path $PSScriptRoot -Parent
$spec = Get-Content (Join-Path $root 'design/railway_admin/spec.json') -Raw | ConvertFrom-Json
$pal = $spec.palette | ForEach-Object { , @([Convert]::ToInt32($_[1].Substring(1, 2), 16), [Convert]::ToInt32($_[1].Substring(3, 2), 16), [Convert]::ToInt32($_[1].Substring(5, 2), 16)) }
$faces = @(
    @(@(0, 0, -1), @(@(0,0,0), @(1,0,0), @(1,1,0), @(0,1,0))), @(@(0, 0, 1), @(@(1,0,1), @(0,0,1), @(0,1,1), @(1,1,1))),
    @(@(-1, 0, 0), @(@(0,0,1), @(0,0,0), @(0,1,0), @(0,1,1))), @(@(1, 0, 0), @(@(1,0,0), @(1,0,1), @(1,1,1), @(1,1,0))),
    @(@(0, 1, 0), @(@(0,1,0), @(1,1,0), @(1,1,1), @(0,1,1))), @(@(0, -1, 0), @(@(0,0,1), @(1,0,1), @(1,0,0), @(0,0,0))))
function Rot($p, $yaw, $pitch) {
    $x = $p[0] - 8; $y = $p[1] - 8; $z = $p[2] - 8
    $cy = [math]::Cos($yaw); $sy = [math]::Sin($yaw); $cp = [math]::Cos($pitch); $sp = [math]::Sin($pitch)
    $x1 = $x * $cy - $z * $sy; $z1 = $x * $sy + $z * $cy
    , @($x1, ($y * $cp + $z1 * $sp), (-$y * $sp + $z1 * $cp))
}
$mapPng = Join-Path $root "design/railway_admin/sample_map.png"
$script:mapImg = if (Test-Path $mapPng) { [System.Drawing.Image]::FromFile($mapPng) } else { $null }
function Render($name, $yawDeg, $pitchDeg) {
    $yaw = $yawDeg * [math]::PI / 180; $pitch = $pitchDeg * [math]::PI / 180
    $W = 900; $H = 900; $S = $H / 24
    $bmp = New-Object System.Drawing.Bitmap $W, $H
    $g = [System.Drawing.Graphics]::FromImage($bmp)
    $g.SmoothingMode = 'AntiAlias'
    $g.Clear([System.Drawing.Color]::FromArgb(150, 160, 172))
    $polys = New-Object System.Collections.ArrayList
    $origin = Rot @(8, 8, 8) $yaw $pitch
    $ord = 0
    foreach ($e in $spec.elements) {
        $ord++
        $cen = Rot @((($e.from[0] + $e.to[0]) / 2), (($e.from[1] + $e.to[1]) / 2), (($e.from[2] + $e.to[2]) / 2)) $yaw $pitch
        foreach ($f in $faces) {
            $n = $f[0]
            $nv = Rot @(($n[0] + 8), ($n[1] + 8), ($n[2] + 8)) $yaw $pitch
            $nv = @(($nv[0] - $origin[0]), ($nv[1] - $origin[1]), ($nv[2] - $origin[2]))
            if ($nv[2] -gt 0) { continue }
            $pts = foreach ($b in $f[1]) { $q = @(0, 1, 2 | ForEach-Object { if ($b[$_]) { $e.to[$_] } else { $e.from[$_] } }); Rot $q $yaw $pitch }
            $light = 0.55 + 0.45 * [math]::Max(0, -$nv[0] * 0.35 + $nv[1] * 0.8 - $nv[2] * 0.5)
            [void]$polys.Add([pscustomobject]@{ o = $ord; d = $cen[2]; l = $light; c = $pal[$e.c]; p = $pts })
        }
        if ($e.n -eq 'map_base' -and $script:mapImg -and $pitch -gt 0.05) {
            $lo = 3.375; $hi = 12.625; $y = 9.65   # the live map's quad (see AdminMapRenderer)
            $d3 = @((Rot @($lo, $y, $lo) $yaw $pitch), (Rot @($hi, $y, $lo) $yaw $pitch), (Rot @($lo, $y, $hi) $yaw $pitch))
            [void]$polys.Add([pscustomobject]@{ o = $ord + 0.5; d = $cen[2]; decal = $d3 })
        }
    }
    # The spec lists parts parent-before-child (plinth, cabinet, desk, keys...), so for views from the front or side that
    # authored order is the correct painter's order. From behind it is not, so sort by depth there (the back is a plain slab).
    $fromBehind = [math]::Abs($yawDeg) -gt 100
    $sorted = if ($fromBehind) { $polys | Sort-Object d -Descending } else { $polys | Sort-Object o }
    foreach ($p in $sorted) {
        if ($p.decal) {
            $dest = $p.decal | ForEach-Object { New-Object System.Drawing.PointF ([single]($W / 2 + $_[0] * $S)), ([single]($H * 0.54 - $_[1] * $S)) }
            $g.InterpolationMode = [System.Drawing.Drawing2D.InterpolationMode]::NearestNeighbor; $g.PixelOffsetMode = [System.Drawing.Drawing2D.PixelOffsetMode]::Half
            $g.DrawImage($script:mapImg, [System.Drawing.PointF[]]$dest)
            continue
        }
        $pp = $p.p | ForEach-Object { New-Object System.Drawing.PointF ([single]($W / 2 + $_[0] * $S)), ([single]($H * 0.54 - $_[1] * $S)) }
        $col = [System.Drawing.Color]::FromArgb([math]::Min(255, [int]($p.c[0] * $p.l)), [math]::Min(255, [int]($p.c[1] * $p.l)), [math]::Min(255, [int]($p.c[2] * $p.l)))
        $g.FillPolygon((New-Object System.Drawing.SolidBrush $col), [System.Drawing.PointF[]]$pp)
        $g.DrawPolygon((New-Object System.Drawing.Pen ([System.Drawing.Color]::FromArgb(110, 0, 0, 0)), 1), [System.Drawing.PointF[]]$pp)
    }
    $out = Join-Path $root "design/railway_admin/preview_$name.png"
    $bmp.Save($out, [System.Drawing.Imaging.ImageFormat]::Png); $g.Dispose(); $bmp.Dispose()
    Write-Host $out
}
Render 'three_quarter' (-35) 28
Render 'front' 0 6
Render 'back' 180 6
