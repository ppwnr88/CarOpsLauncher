# Builds dist\carops-launcher.apk on the computer. The car is not needed.
. "$PSScriptRoot\common.ps1"
$bt = "$Sdk\build-tools\34.0.0"; $jar = "$Sdk\platforms\android-34\android.jar"
if (-not (Test-Path "$bt\aapt2.exe") -or -not (Test-Path $jar)) { Stop-With 'ยังไม่มีเครื่องมือ ให้รัน 0-setup.cmd ก่อน' }
$env:JAVA_HOME = $Jdk
$src = Join-Path $Root 'app\src\main'; $out = Join-Path $Root 'build'; $keys = Join-Path $Root 'keys'
if (Test-Path $out) { Remove-Item $out -Recurse -Force }
New-Item -ItemType Directory -Force $out, "$out\gen", "$out\classes", "$out\dex", $keys, (Split-Path $Apk) | Out-Null

function Step($name, $exe, [string[]]$argv) {
    $o = Invoke-Native $exe $argv
    if ($script:Code -ne 0) { $o | ForEach-Object { Say $_ }; Stop-With "build ไม่ผ่านที่ขั้น $name" }
    Good $name
}
Step 'resources' "$bt\aapt2.exe" @('compile', '--dir', "$src\res", '-o', "$out\res.zip")
# The app compares these with GitHub releases (tag = v + name), so both must grow with time. UTC, for builds in any time zone.
$now = (Get-Date).ToUniversalTime(); $name = $now.ToString('yyyy.MM.dd.HHmm', [cultureinfo]::InvariantCulture) # Not the Thai calendar: 2569 would hide every later update.
$code = [string][int][math]::Floor(($now - [datetime]'2020-01-01').TotalMinutes)
$link = @('link', '-I', $jar, '--manifest', "$src\AndroidManifest.xml", '--java', "$out\gen",
    '--custom-package', 'io.github.homelouis.carops', '--min-sdk-version', '28', '--target-sdk-version', '34',
    '--version-code', $code, '--version-name', $name, '-o', "$out\base.apk")
Step 'link' "$bt\aapt2.exe" ($link + "$out\res.zip")
$java = @(Get-ChildItem "$src\java", "$out\gen" -Recurse -Filter *.java | ForEach-Object FullName)
Step 'java' "$Jdk\bin\javac.exe" (@('-encoding', 'UTF-8', '-nowarn', '-source', '11', '-target', '11', '-classpath', $jar, '-d', "$out\classes") + $java)
$cls = @(Get-ChildItem "$out\classes" -Recurse -Filter *.class | ForEach-Object FullName)
Step 'dex' "$bt\d8.bat" (@('--release', '--min-api', '28', '--lib', $jar, '--output', "$out\dex") + $cls)
Add-Type -AssemblyName System.IO.Compression, System.IO.Compression.FileSystem
$zip = [IO.Compression.ZipFile]::Open("$out\base.apk", 'Update')
try {
    [void][IO.Compression.ZipFileExtensions]::CreateEntryFromFile($zip, "$out\dex\classes.dex", 'classes.dex')
    # aapt2 on Windows writes folders inside assets with a backslash, which Android cannot open, so they are added here.
    foreach ($f in Get-ChildItem "$src\assets" -Recurse -File) {
        $level = if ($f.Extension -in '.webp', '.jpg') { 'NoCompression' } else { 'Optimal' }
        [void][IO.Compression.ZipFileExtensions]::CreateEntryFromFile($zip, $f.FullName, 'assets/' + $f.FullName.Substring("$src\assets\".Length).Replace('\', '/'), $level)
    }
} finally { $zip.Dispose() }
Step 'align' "$bt\zipalign.exe" @('-f', '4', "$out\base.apk", "$out\aligned.apk")
# Keep this key: Android only accepts updates signed with the same one.
$ks = "$keys\alpha-home.jks"
if (-not (Test-Path $ks)) {
    Step 'key' "$Jdk\bin\keytool.exe" @('-genkeypair', '-keystore', $ks, '-storepass', 'alphahome', '-keypass', 'alphahome', '-alias', 'home', '-keyalg', 'RSA', '-keysize', '2048', '-validity', '10000', '-dname', 'CN=Alpha Home')
}
Step 'sign' "$bt\apksigner.bat" @('sign', '--ks', $ks, '--ks-pass', 'pass:alphahome', '--out', $Apk, "$out\aligned.apk")
Good "ได้ไฟล์ $Apk"
