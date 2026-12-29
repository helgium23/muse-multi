# Muse Multi - rebuild the FigCraft file, refresh every PNG in preview\ and export the HTML prototype
$ErrorActionPreference = 'Stop'
$here = Split-Path -Parent $MyInvocation.MyCommand.Path
$cli  = 'C:\Program Files\ArtCraft\FigCraft\figcraft-cli.exe'
$out  = Join-Path $here 'Muse-Multi-UI.figcraft'
$prev = Join-Path $here 'preview'
$tmp  = Join-Path $env:TEMP 'opencode'
New-Item -ItemType Directory -Force -Path $prev, $tmp | Out-Null
Remove-Item (Join-Path $prev '*.png') -ErrorAction SilentlyContinue

Push-Location $here
try {
  node build-design.mjs
  $log = Join-Path $tmp 'muse-run.log'
  $err = Join-Path $tmp 'muse-run.err'
  # figcraft-cli prints its "wrote ..." note on stderr; keep going and check the exit code instead
  $prevEap = $ErrorActionPreference
  $ErrorActionPreference = 'Continue'
  & $cli run 'scripts\muse-multi.commands.json' --out $out > $log 2> $err
  $runCode = $LASTEXITCODE
  $ErrorActionPreference = $prevEap
  if ($runCode -ne 0) { throw "figcraft run failed (exit $runCode) - see $log" }
  $expLine = Get-Content $log | Where-Object { $_ -like '*"command":"file.exportPrototypeHtml"*' } | Select-Object -Last 1
  if (-not $expLine) { throw 'prototype HTML export step missing from log' }
  $exp = $expLine | ConvertFrom-Json
  if (-not $exp.ok) { throw 'prototype HTML export failed' }
  if ($exp.result.warnings.Count -gt 0) {
    Write-Host ('prototype warnings: ' + ($exp.result.warnings -join '; '))
  }
  Write-Host ('prototype HTML: ' + $exp.result.frames + ' frames, ' + [Math]::Round($exp.result.bytes / 1MB, 1) + ' MB')

  $dot = [char]0x00B7
  & $cli export $out -o (Join-Path $prev '00-cover.png') --node "Cover $dot Muse Multi" --scale 1 | Out-Null
  & $cli export $out -o (Join-Path $prev '11-design-system.png') --node "Design System $dot Muse Multi" --scale 1 | Out-Null

  # Flat phone screens: export the frame itself at 2x (keeps rounded transparent corners)
  $direct = [ordered]@{
    '01-beranda.png'      = '01 Beranda'
    '03-buat-profil.png'  = '03 Buat Profil'
    '04-izin-chat.png'    = '04 Izin & Chat'
    '05-pengaturan.png'   = '05 Pengaturan'
    '06-halaman-grup.png' = '06 Halaman Grup'
    '07-buat-grup.png'    = '07 Buat Grup'
    '09-tandai-akun.png'  = '09 Tandai Akun'
  }
  foreach ($file in $direct.Keys) {
    & $cli export $out -o (Join-Path $prev $file) --node $direct[$file] --scale 2 | Out-Null
  }

  # Theme & language variants (frames on 04 Prototipe, resolved via prototype-index.json)
  $idx = Get-Content (Join-Path $here 'scripts\prototype-index.json') -Raw -Encoding UTF8 | ConvertFrom-Json
  $variantNodes = [ordered]@{
    '13-beranda-tanpa-lingkaran.png'  = "* Beranda $dot Lingkaran off"
    '14-pengaturan-gelap.png'         = "* Pengaturan $dot Gelap"
    '15-beranda-gelap.png'            = "* Beranda $dot Gelap"
    '16-beranda-english.png'          = "* Beranda $dot English"
    '17-pengaturan-gelap-english.png' = "* Pengaturan $dot Gelap $dot English"
    '18-sheet-bahasa.png'             = "* Bahasa"
  }
  foreach ($file in $variantNodes.Keys) {
    $node = ($idx | Where-Object { $_.title -like $variantNodes[$file] } | Select-Object -First 1).title
    if (-not $node) { throw "prototype frame not found for $file" }
    & $cli export $out -o (Join-Path $prev $file) --node $node --scale 2 | Out-Null
  }

  # Whole board with the ten screens (1x)
  $layar = "02 $dot Layar"
  & $cli render $out -o (Join-Path $prev '12-semua-layar.png') --page $layar --scale 1 | Out-Null

  # Overlay screens (02, 08, 10): render the whole Layar page at 2x and crop each phone,
  # because exporting the frame directly lets its background blur spill past the frame edge.
  $big = Join-Path $tmp 'layar-2x.png'
  & $cli render $out -o $big --page $layar --scale 2 | Out-Null
  Add-Type -AssemblyName System.Drawing
  $src = [System.Drawing.Bitmap]::FromFile($big)
  $crops = @(
    @{ File = '02-tambah-akun.png';      Col = 1; Row = 0 },
    @{ File = '08-tambah-anggota.png';   Col = 2; Row = 1 },
    @{ File = '10-konfirmasi-hapus.png'; Col = 4; Row = 1 }
  )
  foreach ($c in $crops) {
    $sx = (60 + $c.Col * 470 - 14) * 2
    $sy = (66 + $c.Row * 1020 + 84 - 14) * 2
    $rect = [System.Drawing.Rectangle]::new([int]$sx, [int]$sy, 836, 1744)
    $crop = $src.Clone($rect, $src.PixelFormat)
    $crop.Save((Join-Path $prev $c.File), [System.Drawing.Imaging.ImageFormat]::Png)
    $crop.Dispose()
  }
  $src.Dispose()
}
finally {
  Pop-Location
}
Write-Host 'Selesai: Muse-Multi-UI.figcraft, preview\ dan prototype\Muse-Multi-Prototipe.html diperbarui.'
