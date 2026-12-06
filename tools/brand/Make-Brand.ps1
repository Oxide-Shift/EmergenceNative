# Draws the Emergence Native artwork that other front ends (Cocoon, ES-DE, Daijisho, Steam-style grids) ask for:
#   frontend\brand\hero.png   1920 x 1080   background only: the launcher lays the logo over its middle
#   frontend\brand\logo.png   1960 x 600    seal and name, transparent
#   frontend\brand\icon.png   1024 x 1024   the seal on a plain field, full bleed
#
# Everything here is the project's own: the Breach seal (the same polygons the app draws, Art.java), generated
# blood, cracks and embers, and the app's display face. No game artwork is read or used.
# Run:  powershell -File tools\brand\Make-Brand.ps1     (Windows, needs nothing but .NET's WPF)
param([string]$Out = (Join-Path $PSScriptRoot '..\..\frontend\brand'))
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName PresentationCore, PresentationFramework, WindowsBase
Add-Type -TypeDefinition @'
using System;
public static class BrandPixels {
    // Turns a blurred cloud of blobs into liquid: a hard edge where the cloud is dense enough.
    public static void Liquid(byte[] px, int seed) {
        Random r = new Random(seed);
        for (int i = 0; i < px.Length; i += 4) {
            double a = px[i + 3] / 255.0;
            double k = Math.Max(0, Math.Min(1, (a - 0.5) * 9));
            double shade = 0.72 + 0.28 * Math.Min(1, (a - 0.5) * 2.2) + (r.NextDouble() - 0.5) * 0.05;
            double R = 0x78 * shade, G = 0x0E * shade, B = 0x16 * shade;
            px[i] = (byte)(B * k); px[i + 1] = (byte)(G * k); px[i + 2] = (byte)(R * k); px[i + 3] = (byte)(255 * k);
        }
    }
    public static byte[] Grain(int w, int h, int seed) {
        Random r = new Random(seed);
        byte[] px = new byte[w * h * 4];
        for (int i = 0; i < px.Length; i += 4) {
            bool light = r.Next(100) >= 50;
            int a = light ? r.Next(26) : r.Next(44);
            byte v = (byte)(light ? 0xE9 * a / 255 : 0);
            px[i] = v; px[i + 1] = v; px[i + 2] = v; px[i + 3] = (byte)a;
        }
        return px;
    }
}
'@

$inv = [Globalization.CultureInfo]::InvariantCulture
function N([double]$v) { $v.ToString('0.###', $inv) }
$fontDir = (Resolve-Path (Join-Path $PSScriptRoot '..\..\frontend\assets')).Path
$face = New-Object Windows.Media.GlyphTypeface (New-Object Uri (Join-Path $fontDir 'locust.ttf'))
$family = @($face.FamilyNames.Values)[0]
$fontRef = ('file:///' + ($fontDir -replace '\\', '/') + '/#' + $family)

$RIM = @(
    @(31,32,44,24,50,26,47,34,37,39,30,39), @(53,23,67,26,77,34,71,40,62,34,54,33,51,29), @(79,38,85,51,82,59,74,55,74,46),
    @(83,63,77,75,67,81,64,73,72,67,75,60), @(61,83,48,85,37,80,41,72,50,76,59,75), @(31,75,24,63,23,52,28,43,34,47,33,57,38,66))
$TALONS = @(@(37,61,40,49,45,44,49,48,46,56,46,67,40,72), @(50,61,52,42,57,37,61,42,59,58,60,68,54,74), @(63,60,67,48,71,46,74,50,71,58,69,69,64,71))

function Pts($poly, [double]$cx, [double]$cy, [double]$u, [double]$dx = 0, [double]$dy = 0) {
    $s = New-Object Text.StringBuilder
    for ($i = 0; $i -lt $poly.Count; $i += 2) { [void]$s.Append((N ($cx + ($poly[$i] - 54 + $dx) * $u)) + ',' + (N ($cy + ($poly[$i + 1] - 54 + $dy) * $u)) + ' ') }
    $s.ToString()
}

# The seal. $u = pixels per grid unit; the rim's outer radius is about 31 units.
function Seal-Xaml([double]$cx, [double]$cy, [double]$u) {
    $x = ''
    foreach ($f in $RIM) { $x += "<Polygon Points='$(Pts $f $cx $cy $u 0 2.6)' Fill='#4E463E'/>" }
    foreach ($f in $TALONS) { $x += "<Polygon Points='$(Pts $f $cx $cy $u 0 2.2)' Fill='#4A0C11'/>" }
    foreach ($f in $RIM) {
        $mx = 0; $my = 0; for ($i = 0; $i -lt $f.Count; $i += 2) { $mx += $f[$i]; $my += $f[$i + 1] }
        $mx = $mx / ($f.Count / 2) - 54; $my = $my / ($f.Count / 2) - 54; $len = [Math]::Sqrt($mx * $mx + $my * $my)
        $x += "<Polygon Points='$(Pts $f $cx $cy $u (-$mx / $len * 1.0) (-$my / $len * 1.0))' Fill='#E0353F'/>"
        $x += "<Polygon Points='$(Pts $f $cx $cy $u)'><Polygon.Fill><LinearGradientBrush StartPoint='0.2,0' EndPoint='0.8,1'><GradientStop Color='#FBF4E6' Offset='0'/><GradientStop Color='#E6DCC8' Offset='0.55'/><GradientStop Color='#C9BDA6' Offset='1'/></LinearGradientBrush></Polygon.Fill></Polygon>"
    }
    foreach ($f in $TALONS) {
        $x += "<Polygon Points='$(Pts $f $cx $cy $u)'><Polygon.Fill><LinearGradientBrush StartPoint='0.3,0' EndPoint='0.7,1'><GradientStop Color='#FF4A55' Offset='0'/><GradientStop Color='#E22F3B' Offset='0.45'/><GradientStop Color='#A81C27' Offset='1'/></LinearGradientBrush></Polygon.Fill></Polygon>"
    }
    $x
}

function Save-Png($visual, [int]$w, [int]$h, [string]$path) {
    $visual.Measure((New-Object Windows.Size $w, $h)); $visual.Arrange((New-Object Windows.Rect 0, 0, $w, $h)); $visual.UpdateLayout()
    $rt = New-Object Windows.Media.Imaging.RenderTargetBitmap $w, $h, 96, 96, ([Windows.Media.PixelFormats]::Pbgra32)
    $rt.Render($visual)
    $enc = New-Object Windows.Media.Imaging.PngBitmapEncoder
    $enc.Frames.Add([Windows.Media.Imaging.BitmapFrame]::Create($rt))
    $fs = [IO.File]::Create($path); $enc.Save($fs); $fs.Close()
    $rt
}

function Parse([string]$xaml) {
    [Windows.Markup.XamlReader]::Parse("<Canvas xmlns='http://schemas.microsoft.com/winfx/2006/xaml/presentation' xmlns:x='http://schemas.microsoft.com/winfx/2006/xaml' $xaml</Canvas>")
}

# Blood thrown against a wall: a dense middle, streaks flung outward, drops, and runs pulled down by gravity.
function New-Splatter([int]$s, [int]$seed) {
    $rng = New-Object Random $seed
    $e = ''
    for ($i = 0; $i -lt 28; $i++) {
        $a = $rng.NextDouble() * 6.283; $d = [Math]::Sqrt($rng.NextDouble()) * 0.17 * $s; $rad = (0.03 + $rng.NextDouble() * 0.07) * $s
        $e += "<Ellipse Width='$(N ($rad*2))' Height='$(N ($rad*2*(0.75+$rng.NextDouble()*0.5)))' Canvas.Left='$(N ($s/2+[Math]::Cos($a)*$d-$rad))' Canvas.Top='$(N ($s/2+[Math]::Sin($a)*$d-$rad))' Fill='Black'/>"
    }
    for ($i = 0; $i -lt 38; $i++) {
        $a = $rng.NextDouble() * 6.283; $d = (0.2 + $rng.NextDouble() * 0.24) * $s; $len = (0.035 + $rng.NextDouble() * 0.1) * $s; $wd = $len * (0.14 + $rng.NextDouble() * 0.16)
        $px = $s / 2 + [Math]::Cos($a) * $d; $py = $s / 2 + [Math]::Sin($a) * $d
        $e += "<Ellipse Width='$(N $len)' Height='$(N $wd)' Canvas.Left='$(N ($px-$len/2))' Canvas.Top='$(N ($py-$wd/2))' Fill='Black'><Ellipse.RenderTransform><RotateTransform Angle='$(N ($a*57.2958))' CenterX='$(N ($len/2))' CenterY='$(N ($wd/2))'/></Ellipse.RenderTransform></Ellipse>"
    }
    for ($i = 0; $i -lt 90; $i++) {
        $a = $rng.NextDouble() * 6.283; $d = (0.16 + $rng.NextDouble() * 0.33) * $s; $rad = (0.004 + $rng.NextDouble() * $rng.NextDouble() * 0.02) * $s
        $e += "<Ellipse Width='$(N ($rad*2))' Height='$(N ($rad*2))' Canvas.Left='$(N ($s/2+[Math]::Cos($a)*$d-$rad))' Canvas.Top='$(N ($s/2+[Math]::Sin($a)*$d-$rad))' Fill='Black'/>"
    }
    for ($i = 0; $i -lt 7; $i++) {
        $px = $s * (0.3 + $rng.NextDouble() * 0.4); $top = $s * (0.5 + $rng.NextDouble() * 0.12); $len = $s * (0.12 + $rng.NextDouble() * 0.3); $wd = $s * (0.012 + $rng.NextDouble() * 0.016)
        $e += "<Rectangle Width='$(N $wd)' Height='$(N $len)' RadiusX='$(N ($wd/2))' RadiusY='$(N ($wd/2))' Canvas.Left='$(N $px)' Canvas.Top='$(N $top)' Fill='Black'/>"
        $e += "<Ellipse Width='$(N ($wd*1.9))' Height='$(N ($wd*2.4))' Canvas.Left='$(N ($px-$wd*0.45))' Canvas.Top='$(N ($top+$len-$wd*1.4))' Fill='Black'/>"
    }
    $c = Parse "Width='$s' Height='$s'><Canvas Width='$s' Height='$s'><Canvas.Effect><BlurEffect Radius='$(N ($s*0.016))'/></Canvas.Effect>$e</Canvas>"
    $rt = Save-Png $c $s $s (Join-Path $env:TEMP 'brand-splat.png')
    Remove-Item (Join-Path $env:TEMP 'brand-splat.png') -ErrorAction SilentlyContinue
    $px = New-Object byte[] ($s * $s * 4)
    $rt.CopyPixels($px, $s * 4, 0)
    [BrandPixels]::Liquid($px, $seed)
    [Windows.Media.Imaging.BitmapSource]::Create($s, $s, 96, 96, [Windows.Media.PixelFormats]::Pbgra32, $null, $px, $s * 4)
}

function New-Grain([int]$w, [int]$h) {
    [Windows.Media.Imaging.BitmapSource]::Create($w, $h, 96, 96, [Windows.Media.PixelFormats]::Pbgra32, $null, [BrandPixels]::Grain($w, $h, 7), $w * 4)
}

# Fractures running out from the rim: a jagged path with a branch or two.
function Crack-Paths([double]$cx, [double]$cy, [double]$R, [int]$seed, [double]$reach) {
    $rng = New-Object Random $seed
    $out = New-Object Collections.Generic.List[string]
    for ($i = 0; $i -lt 7; $i++) {
        # Each crack runs outward along its own bearing and only wanders sideways a little, so none cross.
        $bearing = $i / 7 * 6.283 + 0.35 + ($rng.NextDouble() - 0.5) * 0.3
        $steps = 5 + $rng.Next(3); $len = $reach - 0.9 + $rng.NextDouble() * 0.9
        $side = 0.0; $line = ''
        for ($k = 0; $k -le $steps; $k++) {
            $d = 1.08 + $len * $k / $steps
            if ($k -gt 0) { $side += ($rng.NextDouble() - 0.5) * 0.22 }
            $px = $cx + ([Math]::Cos($bearing) * $d - [Math]::Sin($bearing) * $side) * $R
            $py = $cy + ([Math]::Sin($bearing) * $d + [Math]::Cos($bearing) * $side) * $R
            $line += (N $px) + ',' + (N $py) + ' '
            if ($k -eq 2 -or ($k -eq 4 -and $rng.Next(2) -eq 0)) {
                $turn = $bearing + $(if ($rng.Next(2) -eq 0) { 0.7 } else { -0.7 }) + ($rng.NextDouble() - 0.5) * 0.3
                $bl = 0.35 + $rng.NextDouble() * 0.35
                $mx = $px + [Math]::Cos($turn) * $bl * 0.5 * $R + ($rng.NextDouble() - 0.5) * 0.08 * $R
                $my = $py + [Math]::Sin($turn) * $bl * 0.5 * $R + ($rng.NextDouble() - 0.5) * 0.08 * $R
                $out.Add((N $px) + ',' + (N $py) + ' ' + (N $mx) + ',' + (N $my) + ' ' + (N ($px + [Math]::Cos($turn) * $bl * $R)) + ',' + (N ($py + [Math]::Sin($turn) * $bl * $R)))
            }
        }
        $out.Add($line.Trim())
    }
    $out
}
$script:splat = $null
function Scene-Xaml([int]$w, [int]$h, [double]$cx, [double]$cy, [double]$R, [string]$mode = 'full', [int]$seed = 11) {
    # full: everything (covers). bg: the place without the seal, for launchers that lay the logo over it. icon: glow, blood and seal only.
    $u = $R / 31
    $x = "<Rectangle Width='$w' Height='$h' Fill='#100E0E'/>"
    # Light pouring out of the ground.
    $x += "<Ellipse Width='$(N ($R*10.4))' Height='$(N ($R*8.8))' Canvas.Left='$(N ($cx-$R*5.2))' Canvas.Top='$(N ($cy-$R*4.4))'><Ellipse.Fill><RadialGradientBrush><GradientStop Color='#78E0353F' Offset='0'/><GradientStop Color='#30E0353F' Offset='0.3'/><GradientStop Color='#0CE0353F' Offset='0.62'/><GradientStop Color='#00E0353F' Offset='1'/></RadialGradientBrush></Ellipse.Fill></Ellipse>"
    # A column of red light in the dust above the hole.
    $x += "<Polygon Points='$(N ($cx-$R*0.95)),$(N $cy) $(N ($cx-$R*2.3)),$(N ($cy-$R*7.5)) $(N ($cx+$R*2.3)),$(N ($cy-$R*7.5)) $(N ($cx+$R*0.95)),$(N $cy)' Opacity='0.55'><Polygon.Effect><BlurEffect Radius='$(N ($R*0.25))'/></Polygon.Effect><Polygon.Fill><LinearGradientBrush StartPoint='0,1' EndPoint='0,0'><GradientStop Color='#D0E0353F' Offset='0'/><GradientStop Color='#40A52630' Offset='0.45'/><GradientStop Color='#00A52630' Offset='1'/></LinearGradientBrush></Polygon.Fill></Polygon>"
    # Pointed iron ribs standing behind it.
    for ($i = 2; $i -ge 0 -and $mode -ne 'icon'; $i--) {
        $hw = 1.5 + $i * 0.92; $top = -3.1 - $i * 1.5; $sh = -1.2 - $i * 0.75
        $p = "$(N ($cx-$hw*$R)),$(N ($cy+8*$R)) $(N ($cx-$hw*$R)),$(N ($cy+$sh*$R)) $(N $cx),$(N ($cy+$top*$R)) $(N ($cx+$hw*$R)),$(N ($cy+$sh*$R)) $(N ($cx+$hw*$R)),$(N ($cy+8*$R))"
        $col = @('#3A1F22', '#2E1B1D', '#261919')[$i]
        $x += "<Polyline Points='$p' Stroke='$col' StrokeThickness='$(N ((0.3-$i*0.045)*$R))' StrokeMiterLimit='10' Opacity='$(N (0.96-$i*0.2))'/>"
        $x += "<Polyline Points='$p' Stroke='#B8503E' StrokeThickness='$(N (0.03*$R))' Opacity='$(N (0.5-$i*0.14))'><Polyline.RenderTransform><TranslateTransform X='$(N ((0.11-$i*0.02)*$R))'/></Polyline.RenderTransform></Polyline>"
    }
    # Broken ground and its hot seam.
    $rng = New-Object Random ($seed + 3)
    $g = "0,$(N ($cy+$R*1.5)) "
    for ($gx = 0.0; $gx -le $w; $gx += $R * 0.42) { $near = [Math]::Abs($gx - $cx) / $R; $g += "$(N $gx),$(N ($cy + $R * (1.28 + ($rng.NextDouble()-0.5)*0.16 + [Math]::Min(0.35, $near*0.05)))) " }
    $g += "$w,$(N ($cy+$R*1.5))"
    if ($mode -ne 'icon') { $x += "<Polygon Points='$g $w,$h 0,$h' Fill='#0A0808'/>" }
    if ($mode -ne 'icon') { $x += "<Polyline Points='$g' StrokeThickness='$(N ($R*0.05))'><Polyline.Stroke><RadialGradientBrush MappingMode='Absolute' Center='$(N $cx),$(N ($cy+$R*1.3))' GradientOrigin='$(N $cx),$(N ($cy+$R*1.3))' RadiusX='$(N ($R*5))' RadiusY='$(N ($R*5))'><GradientStop Color='#FFFF9A52' Offset='0'/><GradientStop Color='#E0E0353F' Offset='0.3'/><GradientStop Color='#00E0353F' Offset='1'/></RadialGradientBrush></Polyline.Stroke></Polyline>" }
    # Cracks, fading with distance.
    $cr = Crack-Paths $cx $cy $R $seed 2.1
    $mask = "<RadialGradientBrush MappingMode='Absolute' Center='$(N $cx),$(N $cy)' GradientOrigin='$(N $cx),$(N $cy)' RadiusX='$(N ($R*3.5))' RadiusY='$(N ($R*3.5))'><GradientStop Color='#FF000000' Offset='0'/><GradientStop Color='#FF000000' Offset='0.45'/><GradientStop Color='#00000000' Offset='1'/></RadialGradientBrush>"
    $a = ''; $b = ''; $c = ''
    foreach ($p in $cr) {
        $a += "<Polyline Points='$p' Stroke='#050404' StrokeThickness='$(N ($R*0.085))' StrokeLineJoin='Miter' StrokeEndLineCap='Triangle'/>"
        $b += "<Polyline Points='$p' Stroke='#E0353F' StrokeThickness='$(N ($R*0.1))' StrokeEndLineCap='Round'/>"
        $c += "<Polyline Points='$p' Stroke='#FF7A52' StrokeThickness='$(N ($R*0.02))' StrokeEndLineCap='Round' Opacity='0.7'/>"
    }
    if ($mode -ne 'icon') { $x += "<Canvas Width='$w' Height='$h'><Canvas.OpacityMask>$mask</Canvas.OpacityMask>$a<Canvas Opacity='0.3'><Canvas.Effect><BlurEffect Radius='$(N ($R*0.1))'/></Canvas.Effect>$b</Canvas>$c</Canvas>" }
    # The aperture, lit from far below.
    $rng = New-Object Random ($seed + 5); $hp = ''
    for ($i = 0; $i -lt 16; $i++) { $ang = $i / 16 * 6.283; $d = 1.02 + ($rng.NextDouble() - 0.5) * 0.12; $hp += "$(N ($cx+[Math]::Cos($ang)*$d*$R)),$(N ($cy+[Math]::Sin($ang)*$d*$R)) " }
    $holeX = "<Polygon Points='$hp' Fill='Black'/>" + "<Polygon Points='$hp' Opacity='0.55'><Polygon.Fill><RadialGradientBrush Center='0.5,0.45' GradientOrigin='0.5,0.45' RadiusX='0.55' RadiusY='0.55'><GradientStop Color='#0A0203' Offset='0'/><GradientStop Color='#1C0608' Offset='0.42'/><GradientStop Color='#5A1218' Offset='0.7'/><GradientStop Color='#C92A33' Offset='0.9'/><GradientStop Color='#FF9A52' Offset='1'/></RadialGradientBrush></Polygon.Fill></Polygon>"
    $half = $R * 2.25
    # Blood behind the emblem.
    $splatX = "<Image x:Name='splat' Width='$(N ($half*2))' Height='$(N ($half*2))' Canvas.Left='$(N ($cx-$half))' Canvas.Top='$(N ($cy-$half*0.84))' Opacity='0.88'/>"
    if ($mode -eq 'bg') { $x += $splatX + $holeX } elseif ($mode -eq 'icon') { $x += $splatX + (Seal-Xaml $cx $cy $u) } else { $x += $holeX + $splatX + (Seal-Xaml $cx $cy $u) }
    # Embers: a soft glow under each spark.
    $rng = New-Object Random ($seed + 9); $glow = ''; $dots = ''
    for ($i = 0; $i -lt 90; $i++) {
        $ang = $rng.NextDouble() * 6.283; $d = (1.15 + $rng.NextDouble() * $rng.NextDouble() * 2.6) * $R
        $ex = $cx + [Math]::Cos($ang) * $d * 1.1; $ey = $cy + [Math]::Sin($ang) * $d - $rng.NextDouble() * $R * 1.2
        $sz = (0.012 + $rng.NextDouble() * $rng.NextDouble() * 0.04) * $R; $col = @('#FFB36B', '#FF8A5A', '#E0353F')[$rng.Next(3)]; $op = N (0.45 + $rng.NextDouble() * 0.55)
        $glow += "<Ellipse Width='$(N ($sz*6))' Height='$(N ($sz*6))' Canvas.Left='$(N ($ex-$sz*3))' Canvas.Top='$(N ($ey-$sz*3))' Fill='$col' Opacity='$op'/>"
        $dots += "<Ellipse Width='$(N ($sz*2))' Height='$(N ($sz*2))' Canvas.Left='$(N ($ex-$sz))' Canvas.Top='$(N ($ey-$sz))' Fill='$col' Opacity='$op'/>"
    }
    if ($mode -ne 'icon') { $x += "<Canvas Opacity='0.26'><Canvas.Effect><BlurEffect Radius='$(N ($R*0.07))'/></Canvas.Effect>$glow</Canvas><Canvas>$dots</Canvas>" }
    if ($false) {
        $x += "<Rectangle Width='$(N ($w*0.74))' Height='$h'><Rectangle.Fill><LinearGradientBrush StartPoint='0,0' EndPoint='1,0'><GradientStop Color='#FF100E0E' Offset='0'/><GradientStop Color='#E6100E0E' Offset='0.5'/><GradientStop Color='#00100E0E' Offset='1'/></LinearGradientBrush></Rectangle.Fill></Rectangle>"
    }
    $x += "<Rectangle Width='$w' Height='$h'><Rectangle.Fill><RadialGradientBrush Center='0.5,0.48' GradientOrigin='0.5,0.48' RadiusX='0.78' RadiusY='0.9'><GradientStop Color='#00000000' Offset='0.45'/><GradientStop Color='#33000000' Offset='0.75'/><GradientStop Color='#D9000000' Offset='1'/></RadialGradientBrush></Rectangle.Fill></Rectangle>"
    $x += "<Image x:Name='grain' Width='$w' Height='$h' Opacity='$(if ($mode -eq 'icon') { '0.3' } else { '0.45' })'/>"
    $x
}

# The words. Lower-case letters are the face's worn cut; capitals are clean.
function Words-Xaml([double]$x, [double]$y, [double]$size, [bool]$centre = $false, [double]$width = 0) {
    $align = if ($centre) { "TextAlignment='Center' Width='$(N $width)'" } else { '' }
    $shadow = "<TextBlock.Effect><DropShadowEffect Color='Black' BlurRadius='$(N ($size*0.3))' ShadowDepth='$(N ($size*0.04))' Direction='270' Opacity='0.9'/></TextBlock.Effect>"
    "<TextBlock Canvas.Left='$(N $x)' Canvas.Top='$(N $y)' $align FontFamily='$fontRef' FontSize='$(N $size)' Foreground='#F3E9D8' Text='emergence'>$shadow</TextBlock>" +
    "<TextBlock Canvas.Left='$(N ($x + $(if ($centre) { 0 } else { $size*0.04 })))' Canvas.Top='$(N ($y+$size*1.02))' $align FontFamily='$fontRef' FontSize='$(N ($size*0.46))' Foreground='#FF9192' Text='N A T I V E'>$shadow</TextBlock>"
}

function Render-Scene([string]$name, [int]$w, [int]$h, [string]$xaml) {
    $c = Parse "Width='$w' Height='$h' ClipToBounds='True'>$xaml"
    $s = $c.FindName('splat'); if ($s) { $s.Source = $script:splat }
    $g = $c.FindName('grain'); if ($g) { $g.Source = New-Grain $w $h }
    [void](Save-Png $c $w $h (Join-Path $Out $name))
    "{0,-16} {1} x {2}" -f $name, $w, $h
}

New-Item -ItemType Directory -Force -Path $Out | Out-Null
$Out = (Resolve-Path $Out).Path
if (-not $env:TEMP) { $env:TEMP = $Out }
$script:splat = New-Splatter 1400 21

# Three pieces, the way Cocoon and Steam-style launchers assemble an entry: the hero fills the screen, the logo
# is laid over its middle, the icon is the tile in the list.
#   hero: the hole sits low in the middle so the logo stands in the light above it, not across it.
#   icon: the seal, large, on a plain dark red field; launchers round the corners themselves.
Render-Scene 'icon.png' 1024 1024 (Scene-Xaml 1024 1024 512 506 345 'icon')
Render-Scene 'hero.png' 1920 1080 (Scene-Xaml 1920 1080 960 930 215 'bg')

# Transparent: nothing behind it, a dark halo so it reads on any background.
$halo = "<Canvas.Effect><DropShadowEffect Color='Black' BlurRadius='36' ShadowDepth='0' Opacity='0.9'/></Canvas.Effect>"
Render-Scene 'logo.png' 1960 600 ("<Canvas Width='1960' Height='600'>$halo" + (Seal-Xaml 300 300 8.8) + (Words-Xaml 630 182 140) + '</Canvas>')
foreach ($old in 'banner.png', 'cover.png', 'mark.png', 'hero-clean.png') { Remove-Item (Join-Path $Out $old) -ErrorAction SilentlyContinue }

# The copy that ships inside the app (frontend\assets\brand) and is saved to the player's Pictures folder on
# first start: the same three names, the icon and logo at reduced size.
$App = Join-Path $PSScriptRoot '..\..\frontend\assets\brand'
New-Item -ItemType Directory -Force -Path $App | Out-Null
Get-ChildItem $App -File | Remove-Item
function Save-Scaled([string]$name, [double]$scale) {
    $d = New-Object Windows.Media.Imaging.PngBitmapDecoder (New-Object Uri (Join-Path $Out "$name.png")), 'PreservePixelFormat', 'OnLoad'
    $src = New-Object Windows.Media.Imaging.TransformedBitmap $d.Frames[0], (New-Object Windows.Media.ScaleTransform $scale, $scale)
    $enc = New-Object Windows.Media.Imaging.PngBitmapEncoder
    $enc.Frames.Add([Windows.Media.Imaging.BitmapFrame]::Create($src))
    $fs = [IO.File]::Create((Join-Path $App "$name.png")); $enc.Save($fs); $fs.Close()
}
Copy-Item (Join-Path $Out 'hero.png') (Join-Path $App 'hero.png')
Save-Scaled 'icon' 0.5; Save-Scaled 'logo' 0.66
Get-ChildItem $App | ForEach-Object { '{0,-16} {1,9:N0} bytes (in the app)' -f $_.Name, $_.Length }
