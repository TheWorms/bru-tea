# Infusion

*[Version française](README.md)*

**Infusion** is an **unofficial** Android app to control the **BRU Maker One** tea machine over Bluetooth: start a
tea from your phone and follow it to the cup, schedule it for later, keep your own list of teas and send it to the
machine. It is not written, supported or endorsed by BRU; “BRU” and “Maker One” belong to their owners.

<p align="center"><img src="docs/captures/accueil.jpg" width="280" alt="Infusion's home screen: the machine connected, “Brew again”, the favourites"></p>

The screenshot comes from the French version of the app; it also runs in English.

**The full illustrated guide: [the wiki](https://github.com/TheWorms/bru-tea/wiki/English).**

## Download

Android 13 or later, with Bluetooth LE.

**[Latest release](https://github.com/TheWorms/bru-tea/releases/latest)**: install the
`Infusion.<version>.apk` file. After that, the app offers its own updates. Step by step: [Installing](https://github.com/TheWorms/bru-tea/wiki/Installing).

## In short

- **Brew** from the phone: the machine comes alive on screen, the leaves dance while brewing, and a notification
  follows the tea with the app closed. → [Brewing](https://github.com/TheWorms/bru-tea/wiki/Brewing)
- **Schedule** a tea: the machine starts on its own at the chosen time, even with the phone away. → [Timer](https://github.com/TheWorms/bru-tea/wiki/Timer)
- **My teas**: your own list, with sheets from a public database of several hundred teas. → [My teas](https://github.com/TheWorms/bru-tea/wiki/My-teas)
- **The machine**: up to 10 teas sent to it, its language, units and clock. → [Machine tab](https://github.com/TheWorms/bru-tea/wiki/Machine-tab)
- **Its requests** (water, lid, cup…) shown at once, with a beep and vibration. → [Machine requests](https://github.com/TheWorms/bru-tea/wiki/Machine-requests)
- **No machine firmware updates**: those remain with the official app.

Everything it does: [Features](https://github.com/TheWorms/bru-tea/wiki/Features); what changed: [Changelog](https://github.com/TheWorms/bru-tea/wiki/Changelog).

## Build

Android SDK (compileSdk 35) and JDK 17 to 21:

```bash
./gradlew assembleDebug          # debug APK
./gradlew testDebugUnitTest      # JVM tests (Robolectric)
```

After the tests, `app/build/captures/` holds screenshots of the main screens in French and English.

A signed build (`assembleRelease`) reads its key from a properties file outside the repository
(`infusion.releaseSigning`); without it, the release APK is unsigned.

## Data

Everything stays on the phone (Room database, DataStore settings, photos in the app's private files).
The app only goes online to read the public tea database (tea-db) and its updates (this repository's GitHub Releases).

## Licence

MIT — see [LICENSE](LICENSE).
