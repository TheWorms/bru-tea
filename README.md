# Infusion

*[English version](README.en.md)*

**Infusion** est une app Android **non officielle** pour piloter en Bluetooth la machine à thé **BRU Maker One** :
lancer un thé depuis le téléphone et le suivre jusqu'à la tasse, le programmer pour plus tard, garder sa liste de thés
et l'envoyer sur la machine. Elle n'est ni écrite, ni soutenue, ni approuvée par BRU ; « BRU » et « Maker One »
appartiennent à leurs propriétaires.

<p align="center"><img src="docs/captures/accueil.jpg" width="280" alt="L'accueil d'Infusion : la machine connectée, « Refaire », les favoris"></p>

**Le guide complet, illustré : [le wiki](https://github.com/TheWorms/bru-tea/wiki).**

## Télécharger

Android 13 ou plus récent, avec Bluetooth LE.

**[Dernière version](https://github.com/TheWorms/bru-tea/releases/latest)** : installe le fichier
`Infusion.<version>.apk`. Ensuite, l'app propose elle-même ses mises à jour. Pas à pas : [Installer](https://github.com/TheWorms/bru-tea/wiki/Installer).

## En bref

- **Infuser** depuis le téléphone : la machine s'anime à l'écran, les feuilles dansent pendant l'infusion, une
  notification suit le thé app fermée. → [Infuser](https://github.com/TheWorms/bru-tea/wiki/Infuser)
- **Programmer** un thé : la machine démarre seule à l'heure choisie, même téléphone éloigné. → [Minuteur](https://github.com/TheWorms/bru-tea/wiki/Minuteur)
- **Mes thés** : sa propre liste, avec les fiches d'une base publique de plusieurs centaines de thés. →
  [Mes thés](https://github.com/TheWorms/bru-tea/wiki/Mes-th%C3%A9s)
- **La machine** : jusqu'à 10 thés envoyés sur elle, sa langue, ses unités, son heure. → [Onglet Machine](https://github.com/TheWorms/bru-tea/wiki/Onglet-Machine)
- **Ses demandes** (eau, couvercle, tasse…) montrées tout de suite, avec bip et vibration. →
  [Demandes de la machine](https://github.com/TheWorms/bru-tea/wiki/Demandes-de-la-machine)
- **Pas de mise à jour du firmware** de la machine : elle reste réservée à l'app officielle.

Tout ce qu'elle fait : [Fonctionnalités](https://github.com/TheWorms/bru-tea/wiki/Fonctionnalit%C3%A9s) ; ce qui a changé : [Journal des versions](https://github.com/TheWorms/bru-tea/wiki/Journal-des-versions).

## Construire

Android SDK (compileSdk 35) et JDK 17 à 21 :

```bash
./gradlew assembleDebug          # APK de débogage
./gradlew testDebugUnitTest      # tests JVM (Robolectric)
```

`app/build/captures/` reçoit, après les tests, des captures des écrans principaux en français et en anglais.

Une construction signée (`assembleRelease`) lit sa clé dans un fichier de propriétés hors du dépôt
(`infusion.releaseSigning`) ; sans lui, l'APK de version n'est pas signée.

## Données

Tout reste sur le téléphone (base Room, réglages DataStore, photos dans les fichiers privés de l'app).
L'app ne lit en réseau que la base de thés publique (tea-db) et ses mises à jour (Releases GitHub de ce dépôt).

## Licence

MIT — voir [LICENSE](LICENSE).
