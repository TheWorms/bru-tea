<p align="center"><img src="docs/captures/icone.png" width="96" alt="Infusion icon"></p>

<h1 align="center">Infusion</h1>

<p align="center"><b>Your BRU Maker One tea machine, controlled from your phone.</b></p>

<p align="center">
  <a href="https://github.com/TheWorms/bru-tea/releases/latest"><img alt="Latest release" src="https://img.shields.io/github/v/release/TheWorms/bru-tea?label=version&color=5b7a45"></a>
  <img alt="Android 13 or later" src="https://img.shields.io/badge/Android-13%2B-3DDC84?logo=android&logoColor=white">
  <img alt="French, English and German" src="https://img.shields.io/badge/languages-French%20%7C%20English%20%7C%20German-8ca674">
  <a href="LICENSE"><img alt="MIT licence" src="https://img.shields.io/badge/licence-MIT-informational"></a>
</p>

<p align="center">
  <a href="https://github.com/TheWorms/bru-tea/releases/latest"><img alt="Download Infusion" src="https://img.shields.io/badge/Download-Infusion-5b7a45?style=for-the-badge&logo=android&logoColor=white"></a>
  <a href="https://github.com/TheWorms/bru-tea/wiki/English"><img alt="Wiki: the illustrated guide" src="https://img.shields.io/badge/Wiki-1f3a3d?style=for-the-badge"></a>
  <a href="https://github.com/TheWorms/bru-tea/wiki/Changelog"><img alt="Changelog" src="https://img.shields.io/badge/Changelog-1f3a3d?style=for-the-badge"></a>
  <a href="https://github.com/TheWorms/bru-tea/wiki/Coming-soon"><img alt="Coming soon" src="https://img.shields.io/badge/Coming%20soon-1f3a3d?style=for-the-badge"></a>
</p>

<p align="center"><a href="README.md">Version française</a></p>

<img src="docs/captures/accueil.jpg" align="right" width="260" alt="Infusion's home screen: the machine connected, Brew again, the favourites">

Infusion is an **unofficial** Android app for the BRU Maker One tea machine: start a tea from your phone and follow
it to the cup, schedule it for later, keep your list of teas and send it to the machine. (Screenshots from the French
version; the app also runs in English and German.)

### What it does

- **Brew**: the machine comes alive on screen, the leaves dance while brewing, a notification follows the tea with
  the app closed. [→ Brewing](https://github.com/TheWorms/bru-tea/wiki/Brewing)
- **Schedule**: the machine starts the tea on its own at the chosen time, even with the phone away. [→ Timer](https://github.com/TheWorms/bru-tea/wiki/Timer)
- **My teas**: your list, with the sheets and photos of a public database of several hundred teas. [→ My teas](https://github.com/TheWorms/bru-tea/wiki/My-teas)
- **The machine**: up to 10 teas sent to it, its language, units and clock. [→ Machine tab](https://github.com/TheWorms/bru-tea/wiki/Machine-tab)
- **Its requests** (water, lid, cup…) shown at once, with a beep and vibration. [→ Machine requests](https://github.com/TheWorms/bru-tea/wiki/Machine-requests)
- **No machine?** A simulated one lets you explore the app. [→ Pairing the machine](https://github.com/TheWorms/bru-tea/wiki/Pairing-the-machine)
- **Backup** of your teas in a file, a **widget** and shortcuts to brew the last tea again.
  [→ Machine tab](https://github.com/TheWorms/bru-tea/wiki/Machine-tab)

[All the features](https://github.com/TheWorms/bru-tea/wiki/Features) · [Changelog](https://github.com/TheWorms/bru-tea/wiki/Changelog)

### Coming soon

- **Cold tea** and **hot water**;
- **leaf rinsing**, **multiple infusions**, **shared cup**;
- **machine settings**: sound, light, screen saver, lid reminder.

These features exist in the machine; each one will come after a test on a real machine. [→ Coming soon](https://github.com/TheWorms/bru-tea/wiki/Coming-soon)

<br clear="right">

## Install in 3 steps

1. On your phone (Android 13 or later), open the **[latest release](https://github.com/TheWorms/bru-tea/releases/latest)** and download
   `Infusion.<version>.apk`.
2. Open the file and allow the installation (the app is not on the Play Store).
3. In the app, **Machine tab → Pair the machine**, with the phone close to the machine.

After that, the app updates itself. Step by step: [Installing](https://github.com/TheWorms/bru-tea/wiki/Installing) and [Pairing the machine](https://github.com/TheWorms/bru-tea/wiki/Pairing-the-machine).

## Get involved

- **An idea, a request, a bug?** Open an [issue](https://github.com/TheWorms/bru-tea/issues/new): what you wanted to do, what happened, the app version
  and your phone.
- **A fix or a new feature in the code?** Send a [pull request](https://github.com/TheWorms/bru-tea/pulls).
- **Your tea photos for the Théothèque.** The tea database ([tea-db](https://github.com/TheWorms/tea-db)) is looking for photos: more than a third of
  the sheets don't have one yet. Open an [issue on tea-db](https://github.com/TheWorms/tea-db/issues/new) with your photo, the tea's name and your
  agreement to share it under a free licence (CC BY 4.0). The right photo: landscape, the dry tea with the brewed cup
  next to it, no brand, packaging or text. [See the catalogue](https://theworms.github.io/tea-db/)
- **You like the app?** Share this repository's link with anyone who has a BRU Maker One.

Details: [Contributing](https://github.com/TheWorms/bru-tea/wiki/Contributing).

## Build

Android SDK (compileSdk 36) and JDK 17 to 21:

```bash
./gradlew assembleDebug          # debug APK
./gradlew testDebugUnitTest      # JVM tests (Robolectric)
```

After the tests, `app/build/captures/` holds screenshots of the main screens in French, English and German.

A signed build (`assembleRelease`) reads its key from a properties file outside the repository
(`infusion.releaseSigning`); without it, the release APK is unsigned.

## Data

Everything stays on the phone (Room database, DataStore settings, photos in the app's private files).
The app only goes online to read the public tea database (tea-db) and its updates (this repository's GitHub Releases).
Details: [privacy policy](docs/privacy.md).

## Licence

MIT — see [LICENSE](LICENSE). Infusion is not written, supported or endorsed by BRU; “BRU” and “Maker One” belong to
their owners.
