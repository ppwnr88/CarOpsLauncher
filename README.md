<img src="docs/hero.png" alt="CarOps: a clean home screen for Android car screens">

# CarOps Xpander

สำหรับ Mitsubishi Xpander Cross HEV 2026 จอเดิมและ Carlinkit Tbox Ultra 2 ดู [คู่มือติดตั้งและรายการรุ่น Xpander ในไทย](docs/xpander-tbox.md) แอปเริ่มที่ธีมถนนและเปิดแผนที่แบบเต็มจอ

CarOps replaces the crowded launcher on an Android car head unit with one calm screen: the map, your speed, your music, and what your car needs next. No root, no account, no ads, and you can go back to the original home screen at any time.

**[Install on the Tbox](docs/xpander-tbox.md)** · [Upstream FAQ](FAQ.md) · [Upstream CarOps](https://github.com/homelouis/CarOpsLauncher)

## Your car reminds you before it is due

![Car care list with road tax due in 12 days and engine oil due in 750 km](docs/screenshots/car-care.png)

Road tax, insurance, engine oil, air filter, tyres, or anything you add. Each item counts down by date or by distance.

- The item due soonest is on the home screen, under the speedometer. Tap it to see the others; one that is nearly due comes back by itself. Press and hold to open the list.
- It changes colour when it is close: 7, 15 or 30 days before a date, or within 1,000 km.
- One tap after the service or renewal starts the next countdown.

<img src="docs/care-tap.gif" width="400" alt="Tapping the strip under the speedometer to see road tax, engine oil and insurance">

Enter your odometer once. CarOps adds the distance you drive from GPS while its home screen is showing. It does not count while another app fills the screen, so correct the number now and then. On cars that share their trip meter (see below) it follows the car instead and misses nothing.

## Your own car on the road

![A car driving along a road in the evening and following a bend](docs/road.gif)

The My road theme shows your car from behind, on a road that follows your real drive.

- It moves with your speed and stops when you stop.
- The road and the car turn together. Xpander uses changes in GPS heading on the Tbox. Its rear lamps respond to deceleration.
- Open **Settings → Car and road → View car in 3D** to orbit the selected Xpander exterior, pinch to zoom, or jump to a preset view.
- It is dry, wet, rainy, stormy or foggy like the weather outside, and the sun and light follow the clock.
- Open **Settings → Car and road** to pick a [Thai-market Xpander model](docs/xpander-tbox.md#รุ่น-xpander-ในแอป). The other cars and their paint options are also available.
- Choose the night sky too.

Set the movement to full, gentle or off.

## Seven layouts, for either side of the car

![Seven themes, each with the map, speed and music in a different place](docs/themes.gif)

Give the map most of the screen, put a big clock over a live sky, or keep it minimal. Pick one of four speedometers, or let the theme choose.

![The first-start question about the steering wheel, then the home screen for each side](docs/side.gif)

CarOps asks which side your steering wheel is on when you first open it, and keeps the controls within reach. Change it later in Settings > Look.

## Two apps side by side

![Dragging the slider to resize the two apps, then swapping sides](docs/split.gif)

Keep the map open next to your music, or pair any two apps.

- Drag the slider to size them. Each app can take 30 to 70% of the width.
- Swap sides with one tap.
- Save up to three pairs with their sizes, and open one with a tap.
- Video apps pause above 5 km/h, if they accept the pause command. Music keeps playing.

Open it from Shortcuts or Apps, or put a Split screen button on the app bar. It is new and has only been tested in an emulator so far, and some apps may not fit a narrow window. If one half stays empty, see [FAQ.md](FAQ.md#split-screen).

## Glass you can tune

![The glass opacity slider moving from clear to solid](docs/glass.gif)

Slide from clear to nearly solid. Clear looks best at night, solid is easier to read in bright sun.

## A speedometer that warns you

![The speedometer rising to 100 km/h and turning red](docs/drive.gif)

Speed comes from GPS, so there is nothing to wire up. The number turns red above the limit you set, and the light behind the screen follows your speed.

<img src="docs/car-data.gif" width="400" alt="Tapping the speedometer to switch between trip A, trip B and the odometer">

**Car data, on some Honda cars.** If the unit has the `com.spd.carinfo` service and a Raise CAN box for Honda, average fuel use and trip distance appear under the speed. Tap the dial to switch between trip A, trip B and the odometer. CarOps only reads this data and never sends anything to the car. The box does not send the total odometer, trip B or temperatures, so CarOps counts the first two itself. New, and not yet checked on a long drive.

## A coffee break every hour

The speedometer shows how long you have been driving, counted in seconds from when the car starts. After each full hour CarOps asks if you would like to stop for a coffee.

- The question takes the place of the music card for a minute, or until you tap Got it. If another app is open, a short message shows on top of it.
- The time goes on while you use other apps. It starts again with the car, or when you drive on after standing for 15 minutes.
- Turn it off in Settings > Driving and care. It is new and has only been tested in an emulator so far.

## A compass above your speed

![The compass sliding from north to east and back while the car turns](docs/compass.gif)

See which way you are heading without looking at the map. The compass slides as the car turns, and layouts with a small speedometer show a needle in the corner instead.

It uses the GPS heading, so it starts once you drive faster than about 5 km/h and keeps the last heading, dimmed, while you are stopped. Turn it off in Settings > Look. It is new and has only been tested in an emulator so far.

## PM2.5 dust where you are

![PM2.5 at 22 with a green dot under the date, and the message with the station name after a tap. Below: the same number in the Real sky and Centre dial themes](docs/pm25.webp)

See the dust level at a glance, next to the time or the weather.

- In Thailand it comes from the nearest official [Air4Thai](https://air4thai.pcd.go.th) station within 30 km. Tap the number to see which one and how far away it is.
- Elsewhere, or when no station answers, it is an estimate from [Open-Meteo](https://open-meteo.com), which often reads lower than a real station.
- It is the average of the last 24 hours in µg/m³, so it can differ from apps that show the last hour.

| Dot | PM2.5 | Level in the Thai index |
|---|---|---|
| 🔵 Blue | up to 15 | Very good |
| 🟢 Green | up to 25 | Good |
| 🟡 Yellow | up to 37.5 | Moderate |
| 🟠 Orange | up to 75 | Starts to affect health |
| 🔴 Red | above 75 | Affects health |

The Map first and Minimal themes show it only in Settings > Map and weather, where you can also turn it off.

## Light, dark, and your own background

![Different backgrounds in light and dark mode](docs/backgrounds.gif)

Switch by hand or let it change with the time of day. Choose a moving background, a still one, or your own photo, with any layout.

![The Minimal theme with the light line background and metal icons](docs/minimal.jpg)

The metal icons were drawn for CarOps. If you prefer plain lines, switch in Settings > Look.

## Also on the screen

- **The real Google Maps app**, Waze or another map app, live inside the home screen. No API key.
- **Music from any app**, such as Spotify or YouTube Music, with cover art, volume and mute.
- **Your apps** in a bar you arrange yourself, with large buttons. The map and music cards can use any app too.
- **Weather** for where you are.
- **Brightness, glass and car settings** one tap away in Shortcuts.
- **Updates from GitHub**, offered on their own only while parked, or whenever you open them from Shortcuts. Skip one for 24 hours if it is a bad time.
- **English and Thai**, following the unit's language.

## Will it work on my screen?

| | |
|---|---|
| Android | 9 or newer. The map opens full screen by default. The Tbox Ultra 2 ships with Android 15. |
| Screen | Any shape. Wide, extra wide and square screens share one layout that stretches to fit. Upright screens get their own. |
| Used in a real car upstream | 2000x1200 |
| Upstream emulator checks | 1024x600, 1024x768, 1280x720, 1280x800, 1920x480, 1920x720, 1920x1080, 1080x1080, 768x1024, 800x1280 and 1080x1920 (upright), and Android 9 and 10 |

The Tbox projection and firmware settings require an in-car check.

## Install

Follow the [Tbox installation and rollback guide](docs/xpander-tbox.md). Build `dist/carops-launcher.apk` with `tools/build.sh` on macOS or `2-build.cmd` on Windows.

## Support: buy the developer a coffee

<img src="docs/coffee-qr.png" width="240" alt="Thai QR payment code to buy the CarOps developer a coffee">

Every feature of CarOps is free. If you like it, you can buy the developer a coffee: scan the code with your banking app and enter any amount.

**This code works with Thai banking apps only.**

## Privacy

CarOps sends your approximate location to [Open-Meteo](https://open-meteo.com) for the weather and for dust where no station is near, both of which you can turn off, and asks GitHub for updates. In Thailand it reads the list of stations from [Air4Thai](https://air4thai.pcd.go.th) without sending your location. It collects no usage statistics.

## For developers

Plain Java, no Gradle and no libraries. Use `tools/build.sh` on macOS. The following scripts are for Windows.

| Script | What it does |
|---|---|
| `0-setup.cmd` | Downloads the build tools into `.tools`. Run it once. |
| `1-check.cmd` | Reads information from a connected unit without changing its settings. |
| `2-build.cmd` | Builds `dist\carops-launcher.apk`. |
| `3-install.cmd` | Installs the build, grants its permissions and makes it Home. Goes back if it does not start. |
| `restore.cmd` | Restores the original home screen. `-Uninstall` also removes CarOps. |
| `4-release.cmd` | For the repo owner. Publishes a release, with notes from `release-notes.md`. |

Add `-Ip ADDRESS:PORT` to connect over Wi-Fi.

- Every text on screen needs both languages: `Lang.t("ไทย", "English")`.
- In a fork, change `REPO` in `Update.java` to your repo. A unit accepts only updates signed with the key it was installed with, so keep your `keys` folder safe.
- `keys` and `backup` stay out of Git. They hold the signing key and screenshots that can show where you live.
- The banner is made from [docs/hero.html](docs/hero.html).

## License

[MIT](LICENSE). The Saira and Anuphan fonts use the SIL Open Font License. Google Maps, Waze, Spotify and YouTube belong to their owners, and CarOps is not connected to them.
