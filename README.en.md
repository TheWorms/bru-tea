# Infusion

*[Version française](README.md)*

**Infusion** is an **unofficial** Android app to control the **BRU Maker One** tea machine over Bluetooth.
It is not written, supported or endorsed by BRU; “BRU” and “Maker One” belong to their owners.

## Download

Android 13 or later, with Bluetooth LE.

**[Latest version](https://github.com/TheWorms/bru-tea/releases/latest)**: install the
`Infusion.<version>.apk` file (Android asks you to allow installing apps from your browser).
The app then offers its own updates: the first one asks you to allow Infusion to install apps, then
for Android's confirmation; later ones install without confirmation.

## What it does

- Home: the machine (status, blinking machine requests, “Brew again”, manual mode) and your favourites.
- Teas: your own list (photo, settings, notes), with suggestions and sheets taken from a public tea
  database (repository [TheWorms/tea-db](https://github.com/TheWorms/tea-db), see `docs/base-thes.md`).
- Brewing from the phone, followed on screen and in a notification, even with the app closed.
- Timer: schedule a tea at a chosen time; the machine keeps it and starts on its own, even with the
  phone away. The home screen shows the scheduled tea and lets you cancel it.
- Machine: up to 10 teas synced to the machine (only on request), machine name, language
  (French, English) and units, clock.
- No machine firmware updates: those remain with the official app.

The machine's Bluetooth protocol is implemented in `app/src/main/java/fr/theworms/infusion/ble/`.

## Screenshots

| Teas | Edit a tea | Brew |
|:---:|:---:|:---:|
| <img src="docs/captures/thes.jpg" width="240" alt="Tea list"> | <img src="docs/captures/modifier.jpg" width="240" alt="Editing a tea, database suggestions"> | <img src="docs/captures/infuser.jpg" width="240" alt="Manual brewing"> |

| Machine | Settings |
|:---:|:---:|
| <img src="docs/captures/machine.jpg" width="240" alt="Teas synced to the machine"> | <img src="docs/captures/reglages.jpg" width="240" alt="Machine and app settings"> |

| Brew or schedule | Timer |
|:---:|:---:|
| <img src="docs/captures/minuteur-infuser.jpg" width="240" alt="Brew now or schedule the tea"> | <img src="docs/captures/minuteur-programmer.jpg" width="240" alt="Choosing the timer's start time"> |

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
