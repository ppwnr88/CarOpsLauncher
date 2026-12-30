# In the car, second visit. Installs the ready-made APK and makes it Home. Undoes itself if it does not start.
param([string]$Ip)
. "$PSScriptRoot\common.ps1"
if (-not (Test-Path $Apk)) { Stop-With 'ยังไม่มีไฟล์แอป ให้รัน 2-build.cmd บนคอมก่อน ยังไม่ต้องสตาร์ทรถ' }
Connect-Car $Ip
$orig = Save-OriginalHome
if (-not $orig) { Stop-With 'อ่านหน้าหลักเดิมไม่ได้ จึงยังไม่ติดตั้ง เพื่อให้ย้อนกลับได้แน่นอน' }
$o = Invoke-Adb 'install' '-r' $Apk
if ("$o" -notmatch 'Success') { Stop-With "ติดตั้งไม่สำเร็จ: $o" }
Good 'ติดตั้งแอปแล้ว'

function Grant($name, $cmd) {
    $r = "$(Invoke-Car $cmd)"
    if ($script:Code -ne 0 -or $r -match 'Exception|Error|Unknown') { Warn "ให้สิทธิ์ $name ไม่ได้ ไปเปิดเองได้ในหน้าตั้งค่าของแอป" } else { Good "สิทธิ์: $name" }
}
Grant 'ตำแหน่ง (ความเร็ว อากาศ)' "pm grant $Pkg android.permission.ACCESS_COARSE_LOCATION && pm grant $Pkg android.permission.ACCESS_FINE_LOCATION"
Grant 'ปรับความสว่าง' "appops set $Pkg WRITE_SETTINGS allow"
Grant 'ควบคุมเพลง' "cmd notification allow_listener $Pkg/$Classes.MediaAccessService"

Grant 'ติดตั้งอัปเดต' "appops set $Pkg REQUEST_INSTALL_PACKAGES allow"
if (Enable-Windows) { Good 'เปิดโหมดหน้าต่างให้แผนที่' } else { Warn 'เปิดโหมดหน้าต่างไม่ได้ แผนที่จะเปิดเต็มจอแทน' }

Invoke-Car 'am force-stop com.google.android.apps.maps' | Out-Null # A full-screen Maps left open would cover the new Home.
Invoke-Car "cmd package set-home-activity --user 0 $HomeActivity" | Out-Null
Invoke-Car 'logcat -c' | Out-Null
Invoke-Car 'input keyevent KEYCODE_HOME' | Out-Null
Start-Sleep 4
$alive = "$(Invoke-Car "pidof $Pkg")".Trim()
$crash = @(Invoke-Car 'logcat -d -b crash' | Where-Object { $_ -match [regex]::Escape($Pkg) })
if (-not (Test-OurHome) -or -not $alive -or $crash.Count) {
    Invoke-Car 'logcat -d' | Set-Content (Join-Path $Backup 'install-failed.txt') -Encoding UTF8
    if (Restore-Home) { Stop-With 'หน้าหลักใหม่ทำงานไม่ถูกต้อง จึงสลับกลับของเดิมให้แล้ว รายละเอียดอยู่ใน backup\install-failed.txt' }
    Stop-With 'หน้าหลักใหม่ทำงานไม่ถูกต้อง และสลับกลับอัตโนมัติไม่ได้ ให้รัน restore.cmd'
}
# The app was called Alpha Home before. Two copies would compete to be Home.
if (@(Invoke-Car 'pm list packages com.alphahome.launcher') -match '^package:com\.alphahome\.launcher$') {
    if ("$(Invoke-Adb 'uninstall' 'com.alphahome.launcher')" -match 'Success') { Good 'ถอนแอปชื่อเดิม (Alpha Home) แล้ว' } else { Warn 'ถอนแอปชื่อเดิม (Alpha Home) ไม่ได้' }
}
Save-Screen (Join-Path $Backup 'after-install.png')
Good 'ตั้งเป็นหน้าหลักแล้ว'
Say "`nเสร็จแล้ว ถอดสายได้เลย ถ้าไม่ชอบ รัน restore.cmd เพื่อกลับไปใช้ของเดิม"
