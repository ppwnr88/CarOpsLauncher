# Shared helpers. Dot-sourced by the other scripts.
$ErrorActionPreference = 'Stop'
try { [Console]::OutputEncoding = [Text.Encoding]::UTF8 } catch {}
$Root   = Split-Path $PSScriptRoot -Parent
$Tools  = Join-Path $Root '.tools'
$Sdk    = Join-Path $Tools 'sdk'
$Jdk    = Join-Path $Tools 'jdk'
$Backup = Join-Path $Root 'backup'
$Apk    = Join-Path $Root 'dist\carops-launcher.apk'
$Pkg    = 'io.github.ppwnr88.carops.xpander'
$Classes = 'io.github.homelouis.carops'
$HomeActivity = "$Pkg/$Classes.MainActivity"
$Adb    = if ($env:ALPHA_ADB) { $env:ALPHA_ADB } else { Join-Path $Sdk 'platform-tools\adb.exe' }
$script:Serial = $null

function Say($t)  { Write-Host $t }
function Good($t) { Write-Host "  OK  $t" -ForegroundColor Green }
function Warn($t) { Write-Host "  !   $t" -ForegroundColor Yellow }
function Stop-With($t) { Write-Host "`n  X   $t" -ForegroundColor Red; exit 1 }

# Runs a program and returns its output lines; exit code is in $script:Code.
function Invoke-Native($exe, [string[]]$argv) {
    $old = $ErrorActionPreference; $ErrorActionPreference = 'Continue'
    try { $out = & $exe @argv 2>&1 | ForEach-Object { "$_" }; $script:Code = $LASTEXITCODE } finally { $ErrorActionPreference = $old }
    return @($out)
}
function Invoke-Adb { $a = @(); if ($script:Serial) { $a += '-s', $script:Serial }; return Invoke-Native $Adb ($a + $args) }
function Invoke-Car($cmd) { return Invoke-Adb 'shell' $cmd }

function Connect-Car([string]$Ip) {
    if (-not (Test-Path $Adb)) { Stop-With 'ยังไม่มี ADB ให้รัน 0-setup.cmd บนคอมก่อน' }
    if ($Ip) { if ($Ip -notmatch ':') { $Ip += ':5555' }; Invoke-Adb 'connect' $Ip | Out-Null }
    Say 'กำลังหาจอรถ... ถ้ามีหน้าต่างขึ้นบนจอ ให้ติ๊ก "อนุญาตเสมอ" แล้วกดอนุญาต'
    $until = (Get-Date).AddSeconds(90); $told = $false
    while ($true) {
        $rows = @(Invoke-Adb 'devices' | Where-Object { $_ -match '^\S+\s+(device|unauthorized|offline)\s*$' })
        $ready = @($rows | Where-Object { $_ -match '\sdevice\s*$' })
        if ($Ip) { $ready = @($ready | Where-Object { $_ -like "$Ip*" }) }
        if ($ready.Count -gt 1) { Stop-With 'เจออุปกรณ์มากกว่า 1 เครื่อง ถอดมือถือหรือเครื่องอื่นออกก่อน แล้วรันใหม่' }
        if ($ready.Count -eq 1) { break }
        if (-not $told -and ($rows -match 'unauthorized')) { Warn 'เจอเครื่องแล้ว รอกดอนุญาตบนจอรถ'; $told = $true }
        if ((Get-Date) -gt $until) { Stop-With 'ไม่เจอจอรถใน 90 วินาที ลองเปลี่ยนช่อง USB หรือสาย และดูว่าเปิด USB debugging แล้ว' }
        Start-Sleep -Milliseconds 700
    }
    $script:Serial = ($ready[0] -split '\s+')[0]
    $model = "$(Invoke-Car 'getprop ro.product.model')".Trim()
    $size  = "$(Invoke-Car 'wm size')"
    Good "ต่อแล้ว: $model  ($($size -replace 'Physical size: ',''))"
    if ($size -notmatch '2000x1200|1200x2000') {
        Warn 'ขนาดจอไม่ตรงกับ Q11 (2000x1200) อาจต่อผิดเครื่อง'
        if ((Read-Host '      ใช่จอรถแน่ไหม พิมพ์ y เพื่อทำต่อ') -ne 'y') { exit 1 }
    }
}

function Get-CarHome {
    $line = Invoke-Car 'cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME' |
        Where-Object { $_ -match '^\S+/\S+$' } | Select-Object -Last 1
    return "$line".Trim()
}
function Test-OurHome { return (Get-CarHome) -like "$Pkg/*" }

function Save-Screen($file) {
    Invoke-Car 'screencap -p /data/local/tmp/ah.png' | Out-Null
    Invoke-Adb 'pull' '/data/local/tmp/ah.png' $file | Out-Null
    Invoke-Car 'rm -f /data/local/tmp/ah.png' | Out-Null
}

# Remembers the factory home screen once. Never overwritten, so restore always has it.
function Save-OriginalHome {
    New-Item -ItemType Directory -Force $Backup | Out-Null
    $f = Join-Path $Backup 'original-home.txt'
    if (Test-Path $f) { return (Get-Content $f -Raw).Trim() }
    $h = Get-CarHome
    if ($h -notmatch '^[\w.]+/[\w.$]+$' -or $h -like "$Pkg/*" -or $h -like 'com.alphahome.launcher/*' -or $h -match 'ResolverActivity') { return $null }
    Set-Content $f $h -Encoding ASCII
    return $h
}
# Lets the map card show the real maps app in a window. The old value is kept for restore.
function Enable-Windows {
    $f = Join-Path $Backup 'original-freeform.txt'
    $now = "$(Invoke-Car 'settings get global enable_freeform_support')".Trim()
    if ($now -eq '1') { return $true }
    if (-not (Test-Path $f)) { Set-Content $f $now -Encoding ASCII }
    Invoke-Car 'settings put global enable_freeform_support 1' | Out-Null
    return "$(Invoke-Car 'settings get global enable_freeform_support')".Trim() -eq '1'
}
function Restore-Windows {
    $f = Join-Path $Backup 'original-freeform.txt'
    if (-not (Test-Path $f)) { return }
    $old = (Get-Content $f -Raw).Trim()
    if ($old -match '^\d+$') { Invoke-Car "settings put global enable_freeform_support $old" | Out-Null }
    else { Invoke-Car 'settings delete global enable_freeform_support' | Out-Null }
    Remove-Item $f
}
function Restore-Home {
    $f = Join-Path $Backup 'original-home.txt'
    if (-not (Test-Path $f)) { return $false }
    $h = (Get-Content $f -Raw).Trim()
    Restore-Windows
    Invoke-Car "cmd package set-home-activity --user 0 '$h'" | Out-Null
    Invoke-Car 'input keyevent KEYCODE_HOME' | Out-Null
    return ((Get-CarHome) -split '/')[0] -eq ($h -split '/')[0]
}
