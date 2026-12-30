# For AI assistants

- **Asked to install, update or remove CarOps Xpander on a Carlinkit Tbox:** follow [the Tbox guide](docs/xpander-tbox.md) using the fork APK.
- **Asked to install, update or remove upstream CarOps on a car screen:** follow [AI-INSTALL.md](AI-INSTALL.md) exactly. Use the published APK. Do not build the app or change files in this repo.
- **Asked about a problem with CarOps:** look it up in [FAQ.md](FAQ.md) first.
- **Asked to change the app:** plain Java in `app/`, no Gradle. The scripts in `tools/` are PowerShell for Windows. `tools/build.ps1` builds, `tools/release.ps1` publishes to every car and is only for the repo owner. Every text on screen needs both languages: `Lang.t("ไทย", "English")`.
- Never commit `keys/` or `backup/`: they hold the signing key and screenshots from a real car.
