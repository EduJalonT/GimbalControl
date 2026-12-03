$ErrorActionPreference = 'Stop'
$w = "$env:LOCALAPPDATA\GimbalWork"
$res = "$w\smali_out\res"
$sd = "$w\symbols"
$tmp = "$env:TEMP\gc-icons"
New-Item -ItemType Directory -Force $tmp | Out-Null
Add-Type -AssemblyName System.Drawing

# name -> symbol, style   (off = white outline, on = filled dark icon in yellow container,
#                          yellow = yellow outline, tile-off / tile-on = BC02 mode pills)
$map = [ordered]@{
    'lp_handle_mode_singlephoto_single_0s_off' = 'photo_camera|tile-off'; 'lp_handle_mode_singlephoto_single_0s_on' = 'photo_camera|tile-on'
    'lp_handle_mode_singlephoto_2s_off' = 'timer|tile-off|2s'; 'lp_handle_mode_singlephoto_2s_on' = 'timer|tile-on|2s'
    'lp_handle_mode_singlephoto_5s_off' = 'timer|tile-off|5s'; 'lp_handle_mode_singlephoto_5s_on' = 'timer|tile-on|5s'
    'lp_handle_mode_singlephoto_10s_off' = 'timer|tile-off|10s'; 'lp_handle_mode_singlephoto_10s_on' = 'timer|tile-on|10s'
    'lp_mode_video_motion_timelapse_off' = 'motion_photos_on|tile-off'; 'lp_mode_video_motion_timelapse_on' = 'motion_photos_on|tile-on'
    'lp_mode_video_hitchcock_off' = 'filter_center_focus|tile-off'; 'lp_mode_video_hitchcock_on' = 'filter_center_focus|tile-on'
    'lp_pano_180_off' = 'panorama|tile-off|180'; 'lp_pano_180_on' = 'panorama|tile-on|180'
    'lp_pano_330_off' = 'panorama|tile-off|330'; 'lp_pano_330_on' = 'panorama|tile-on|330'
    'lp_pano_wide_off' = 'panorama_wide_angle|tile-off'; 'lp_pano_wide_on' = 'panorama_wide_angle|tile-on'
}

function Get-PathD($sym, $fill) {
    $f = "$sd\$sym" + $(if ($fill) { '-fill' } else { '' }) + '.svg'
    $t = [IO.File]::ReadAllText($f)
    $m = [regex]::Match($t, ' d="([^"]+)"')
    if (-not $m.Success) { throw "no path in $f" }
    $m.Groups[1].Value
}

$jobs = @()
foreach ($k in $map.Keys) {
    $files = Get-ChildItem $res -Recurse -File -Filter "$k.png" | Where-Object { $_.Directory.Name -like 'drawable*' }
    foreach ($f in $files) {
        $img = [Drawing.Image]::FromFile($f.FullName); $sz = @($img.Width, $img.Height); $img.Dispose()
        $p = $map[$k].Split('|')
        $jobs += [pscustomobject]@{ Name = $k; File = $f.FullName; W = $sz[0]; H = $sz[1]; Sym = $p[0]; Style = $p[1]; Label = $(if ($p.Count -gt 2) { $p[2] } else { '' }) }
    }
}
"icons to render: $($jobs.Count)"

# lay out cells
$pageW = 1800; $x = 10; $y = 10; $rowH = 0; $cells = New-Object System.Text.StringBuilder
foreach ($j in $jobs) {
    if ($x + $j.W + 10 -gt $pageW) { $x = 10; $y += $rowH + 10; $rowH = 0 }
    $j | Add-Member X $x; $j | Add-Member Y $y
    $mn = [Math]::Min($j.W, $j.H)
    $fill = $j.Style -in @('on', 'tile-on')
    $d = Get-PathD $j.Sym $fill
    switch ($j.Style) {
        'off'      { $s = [Math]::Round($mn * 0.78); $col = '#FFFFFF'; $box = '' }
        'yellow'   { $s = [Math]::Round($mn * 0.86); $col = '#FFF000'; $box = '' }
        'on'       { $s = [Math]::Round($mn * 0.56); $col = '#1E1C00'; $r = [Math]::Round($mn * 0.34); $box = "background:#FFF000;border-radius:${r}px;inset:3%;" }
        'tile-off' { $s = [Math]::Round($j.H * 0.58); $col = '#FFFFFF'; $r = [Math]::Round($j.H / 2); $box = "border:3px solid rgba(255,255,255,.88);border-radius:${r}px;inset:3px;" }
        'tile-on'  { $s = [Math]::Round($j.H * 0.58); $col = '#1E1C00'; $r = [Math]::Round($j.H / 2); $box = "background:#FFF000;border-radius:${r}px;inset:2px;" }
    }
    $boxDiv = if ($box) { "<div style=`"position:absolute;$box`"></div>" } else { '' }
    if ($j.Label) {
        $s = [Math]::Round($j.H * 0.46); $fs = [Math]::Round($j.H * 0.34)
        $inner = "<div style=`"position:absolute;inset:0;display:flex;align-items:center;justify-content:center;gap:2px;`"><svg style=`"width:${s}px;height:${s}px`" viewBox=`"0 -960 960 960`"><path fill=`"$col`" d=`"$d`"/></svg><span style=`"font-family:'RF';font-variation-settings:'wght' 700;font-size:${fs}px;color:$col;line-height:1`">$($j.Label)</span></div>"
    } else {
        $inner = "<svg style=`"position:absolute;left:50%;top:50%;width:${s}px;height:${s}px;transform:translate(-50%,-50%)`" viewBox=`"0 -960 960 960`"><path fill=`"$col`" d=`"$d`"/></svg>"
    }
    [void]$cells.Append("<div style=`"position:absolute;left:$($j.X)px;top:$($j.Y)px;width:$($j.W)px;height:$($j.H)px;`">$boxDiv$inner</div>")
    $x += $j.W + 10; if ($j.H -gt $rowH) { $rowH = $j.H }
}
$pageH = $y + $rowH + 10
$html = "<!doctype html><html><head><meta charset=`"utf-8`"><style>@font-face{font-family:RF;src:url(roboto_flex.ttf);}html,body{margin:0;background:transparent;}</style></head><body><div style=`"position:relative;width:${pageW}px;height:${pageH}px`">$cells</div></body></html>"
[IO.File]::WriteAllText("$tmp\icons.html", $html, (New-Object System.Text.UTF8Encoding($false)))

$edge = "${env:ProgramFiles(x86)}\Microsoft\Edge\Application\msedge.exe"
$shot = "$tmp\sheet.png"
if (Test-Path $shot) { Remove-Item $shot }
$args = @('--headless=new', '--disable-gpu', '--hide-scrollbars', '--default-background-color=00000000', '--force-device-scale-factor=1', "--window-size=$pageW,$pageH", "--user-data-dir=$tmp\edgeprof", "--screenshot=$shot", ("file:///" + ($tmp -replace '\\', '/') + "/icons.html"))
$pr = Start-Process -FilePath $edge -ArgumentList $args -Wait -PassThru -WindowStyle Hidden
if (-not (Test-Path $shot)) { throw "edge did not render (exit $($pr.ExitCode))" }

$sheet = New-Object Drawing.Bitmap($shot)
"sheet: $($sheet.Width)x$($sheet.Height) alpha(0,0)=$($sheet.GetPixel(0,0).A)"
foreach ($j in $jobs) {
    $out = New-Object Drawing.Bitmap($j.W, $j.H, [Drawing.Imaging.PixelFormat]::Format32bppArgb)
    $g = [Drawing.Graphics]::FromImage($out)
    $g.CompositingMode = 'SourceCopy'
    $g.DrawImage($sheet, (New-Object Drawing.Rectangle(0, 0, $j.W, $j.H)), (New-Object Drawing.Rectangle($j.X, $j.Y, $j.W, $j.H)), [Drawing.GraphicsUnit]::Pixel)
    $g.Dispose()
    $out.Save($j.File, [Drawing.Imaging.ImageFormat]::Png); $out.Dispose()
}
$sheet.Dispose()
"rendered $($jobs.Count) icons"
