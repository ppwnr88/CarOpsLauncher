# Install CarOps with an AI assistant

For the Xpander fork and Carlinkit Tbox Ultra 2, use the [Tbox guide](docs/xpander-tbox.md). The procedure below is for the upstream app on Android head units.

**For people:** you do not need to read this file or type any commands. Open an AI assistant that can run commands on your computer (Claude Code, Codex, Gemini CLI, Cursor or similar, on Mac or Windows) and paste:

> Install CarOps on my car screen. Read https://raw.githubusercontent.com/homelouis/CarOpsLauncher/main/AI-INSTALL.md and follow it step by step.

**ภาษาไทย:** ไม่ต้องอ่านไฟล์นี้หรือพิมพ์คำสั่งเอง เปิด AI ที่รันคำสั่งบนคอมได้ (Mac หรือ Windows) แล้ววางข้อความนี้

> ติดตั้ง CarOps บนจอรถให้หน่อย อ่าน https://raw.githubusercontent.com/homelouis/CarOpsLauncher/main/AI-INSTALL.md แล้วทำตามทีละขั้น

---

The rest is for the assistant.

You are installing a ready-made home screen app on an Android car head unit, over ADB. Nothing is built, rooted or flashed, and the factory home screen stays installed. Run the commands yourself. The person only touches the car screen. Talk to them in their language, in short plain sentences, without ADB jargon.

## Rules

- The car must be parked and stay parked. If the engine runs, it must be in open air. If the person says they are driving, stop.
- Prepare everything on the computer (step 1) before asking them to go to the car.
- Do only what is written here. Do not disable, uninstall or reset any other app, do not change other settings, and do not restart the unit without asking.
- Never start factory, test or engineering menus on the unit.
- Screenshots can show the person's home and saved places. Keep them on the computer and never upload or commit them.
- If a check fails, stop, say what happened, and undo with "Go back to the factory home screen" below if Home was already changed.
- Do not say a step worked until its check passed.
- For problems not covered here, read https://raw.githubusercontent.com/homelouis/CarOpsLauncher/main/FAQ.md before trying anything else.

## Commands on Mac and Windows

Every `adb` command below is the same on both. Replace `adb` with the full path from step 1, and add `-s SERIAL` after it once you know the device (step 2). Run one command per call.

- **Windows PowerShell:** call a path with `&`, for example `& "C:\path\adb.exe" devices`. Use `curl.exe`, not `curl`. Do not save screenshots with `>`, it damages them.
- **Git Bash on Windows:** set `MSYS_NO_PATHCONV=1` for each `adb` call, or paths such as `/data/local/tmp` are rewritten. Give computer paths as `C:/...`.
- **macOS:** if `adb connect` says "No route to host" while the unit is on the same Wi-Fi, macOS is blocking local network access. Ask the person to allow the terminal or assistant app in System Settings > Privacy & Security > Local Network, then restart that app. A USB cable avoids this.

## 1. Prepare the computer

1. Make a folder `carops` in the person's home folder and work there. Keep it afterwards: it holds what is needed to undo.
2. If `adb version` already works, use that. Otherwise tell the person you will download Google's Android platform-tools, which come under the Android SDK terms (https://developer.android.com/studio/terms), and ask if that is fine. Then download and unpack into `carops`:
   - Windows: `https://dl.google.com/android/repository/platform-tools-latest-windows.zip`, unpack with `Expand-Archive`
   - macOS: `https://dl.google.com/android/repository/platform-tools-latest-darwin.zip`, unpack with `unzip`
3. Download the app, following redirects (`curl -L`, or `curl.exe -L` on Windows), as `carops/carops-launcher.apk`:
   `https://github.com/homelouis/CarOpsLauncher/releases/latest/download/carops-launcher.apk`
4. Check the file. Read `https://api.github.com/repos/homelouis/CarOpsLauncher/releases/latest`: the asset `carops-launcher.apk` has a `digest` starting with `sha256:`. It must equal the file's SHA-256 (`shasum -a 256 FILE` on macOS, `Get-FileHash FILE` on Windows). If it differs, download once more. If it still differs, stop.

## 2. Connect to the car screen

Ask the person to:

- park, switch the car screen on and leave it on,
- turn on USB debugging in the unit's Developer options. If Developer options is hidden, tap "Build number" in About 7 times,
- put the unit and the computer on the same Wi-Fi, or connect them with a USB cable,
- unplug any phone from the computer,
- not touch the car screen until you say so, except to accept "Allow USB debugging?" if it appears.

Then find the unit:

1. `adb devices`. With a cable it is listed already. `unauthorized` means they still have to accept on the car screen.
2. On Wi-Fi: `adb mdns services`. The unit may show up as `_adb._tcp` with its address and port. Then `adb connect ADDRESS:PORT`.
3. If nothing is listed, ask for the unit's IP address (Wi-Fi details on the unit) and try `adb connect IP:5555`, then `adb connect IP:7575`, which some units use. Do not scan the network.

Continue only with one device in state `device`. If there are several, ask which is the car. Use its serial with `-s` from here on.

Check that it is the right unit:

```
adb shell getprop ro.build.version.sdk
adb shell getprop ro.product.model
adb shell wm size
```

- **SDK:** must be `28` or higher (Android 9). Below 28, stop: the app cannot be installed. On 28 and 29 (Android 9 and 10) say that CarOps has only been tried in an emulator there. Trust this number, not the version in the unit's settings. Many units show a newer Android than they run.
- **Model:** if it looks like a phone, tablet or TV, stop and ask which device is the car screen.
- **Size:** CarOps fits its layout to the shape of the screen, wide or upright. Some units report the size sideways, such as `1200x2000`. That is fine. If the screen really is taller than it is wide, say that upright screens have only been checked in an emulator.
- CarOps has run on one real unit with a 2000x1200 screen. For any other screen, say that it may need adjusting and that the original home screen can be restored.

## 3. Save what is needed to undo

Do this before any change. If the files below already exist from an earlier run, keep them and do not overwrite them.

1. `adb shell cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME`

   The last line is the current home screen, such as `com.spd.home/.FullscreenActivity`. Save it to `carops/original-home.txt`.
   - `io.github.homelouis.carops/...`: CarOps is already Home. Do not save it. List the choices as in the next point and ask the person which one is the original.
   - `ResolverActivity` or nothing: no default is set. List the choices with `adb shell cmd package query-activities --brief -a android.intent.action.MAIN -c android.intent.category.HOME` and ask the person.
2. `adb shell settings get global enable_freeform_support`

   Save the answer (`null`, `0` or `1`) to `carops/original-freeform.txt`.

## 4. Install

Tell the person that Google Maps will close for a moment, then run:

```
adb install -r carops-launcher.apk
```

It must print `Success`. If it does not:

- It hangs: look at the car screen, it may be asking for confirmation.
- `INSTALL_FAILED_UPDATE_INCOMPATIBLE`: a CarOps signed by someone else is installed. Removing it deletes its settings, so ask first.
- `INSTALL_FAILED_VERSION_DOWNGRADE`: a newer version is already there. Keep it and continue.
- Anything else: stop and show the message.

Allow what the app uses. Tell the person what each one is for:

```
adb shell pm grant io.github.homelouis.carops android.permission.ACCESS_COARSE_LOCATION
adb shell pm grant io.github.homelouis.carops android.permission.ACCESS_FINE_LOCATION
adb shell appops set io.github.homelouis.carops WRITE_SETTINGS allow
adb shell cmd notification allow_listener io.github.homelouis.carops/io.github.homelouis.carops.MediaAccessService
adb shell appops set io.github.homelouis.carops REQUEST_INSTALL_PACKAGES allow
```

In order: location for speed and weather (two commands), screen brightness, showing and controlling the current song (Android calls this notification access), and installing its own updates. If the person refuses one, skip it. If one fails, carry on and mention it at the end.

Let Maps open in a window inside the home screen, and make CarOps the home screen:

```
adb shell settings put global enable_freeform_support 1
adb shell am force-stop com.google.android.apps.maps
adb shell cmd package set-home-activity --user 0 io.github.homelouis.carops/.MainActivity
adb logcat -b crash -c
adb shell input keyevent KEYCODE_HOME
```

On Android 9 and 10 (SDK 28 and 29) windows only work after a restart, so Maps opens full screen until then. Ask the person to restart the unit the way they normally do, connect again, and then do the check below. On Android 9, and on Xiaomi, Redmi and POCO devices, the map card shows an Open map button instead of the map. That is intended.

## 5. Check

On a first install, CarOps asks which side the steering wheel is on. Ask the person to touch their side on the car screen, and Android may then ask about location. Maps appears only after that. Do not choose for them. Updates do not ask.

Wait about 8 seconds, then:

1. The `resolve-activity` command from step 3 must now answer `io.github.homelouis.carops/.MainActivity`.
2. `adb shell pidof io.github.homelouis.carops` must print a number.
3. `adb logcat -d -b crash` must not mention `io.github.homelouis.carops`.
4. Take a screenshot and look at it:

   ```
   adb shell screencap -p /data/local/tmp/carops.png
   adb pull /data/local/tmp/carops.png carops-home.png
   adb shell rm /data/local/tmp/carops.png
   ```

   On some units the picture is sideways: turn it 90 degrees clockwise. You should see the clock, speedometer, music card, app bar, and Google Maps in its card (on the left for a right-hand steering wheel, on the right for a left-hand one).

If 1, 2 or 3 fails, go back to the factory home screen and tell the person.

What you may see instead:

- **"New version available" / "มีเวอร์ชันใหม่":** the person can update or skip.
- **Maps fills the screen, or its card is empty:** press Home once more. If it stays that way, the window setting may need a restart. Ask the person to restart the unit the way they normally do, then check again.
- **Speed or weather is missing:** GPS needs open sky and can take a few minutes. Weather needs internet.

## 6. Hand over

Tell the person, briefly:

- It is done, and they can touch the screen again.
- Choose the apps in the bar in Settings > Choose apps (ตั้งค่า > เลือกแอป). Offer nothing else unless they ask.
- The app follows the unit's language: Thai, or English for every other language.
- New versions show up on the screen while parked. Google Play Protect may ask to scan the app during an update.
- The speed comes from GPS and can differ from the dashboard.
- If something goes wrong later, they can ask you again: answers are in FAQ.md, linked in the rules above.
- To undo, they can ask you for the factory home screen, or change it on the unit in CarOps Settings > System > Original home screen.
- **Turn USB debugging off now.** On Wi-Fi, other devices on the same network may be able to control the unit while it is on.

Then run `adb disconnect`. Leave the `carops` folder in place.

## Go back to the factory home screen

Connect as in step 2, then use the values saved in step 3:

```
adb shell cmd package set-home-activity --user 0 ORIGINAL_HOME
adb shell input keyevent KEYCODE_HOME
```

`ORIGINAL_HOME` is the line in `original-home.txt`. Without that file, list the home screens with the `query-activities` command from step 3 and ask the person.

Put the window setting back: if `original-freeform.txt` says `null`, run `adb shell settings delete global enable_freeform_support`. If it holds a number, run `adb shell settings put global enable_freeform_support NUMBER`. Without the file, leave the setting alone.

Check with the `resolve-activity` command from step 3 that the factory home answers.

Only if the person also wants CarOps removed, and after telling them its settings and car care records will be deleted: `adb uninstall io.github.homelouis.carops`.
