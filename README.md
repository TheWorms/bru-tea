<p align="center"><img src="docs/captures/icone.png" width="96" alt="Icône d'Infusion"></p>

<h1 align="center">Infusion</h1>

<p align="center"><b>Ta machine à thé BRU Maker One, pilotée depuis ton téléphone.</b></p>

<p align="center">
  <a href="https://github.com/TheWorms/bru-tea/releases/latest"><img alt="Dernière version" src="https://img.shields.io/github/v/release/TheWorms/bru-tea?label=version&color=5b7a45"></a>
  <img alt="Android 13 ou plus" src="https://img.shields.io/badge/Android-13%2B-3DDC84?logo=android&logoColor=white">
  <img alt="Français, anglais et allemand" src="https://img.shields.io/badge/langues-fran%C3%A7ais%20%7C%20anglais%20%7C%20allemand-8ca674">
  <a href="LICENSE"><img alt="Licence MIT" src="https://img.shields.io/badge/licence-MIT-informational"></a>
</p>

<p align="center">
  <a href="https://github.com/TheWorms/bru-tea/releases/latest"><img alt="Télécharger Infusion" src="https://img.shields.io/badge/T%C3%A9l%C3%A9charger-Infusion-5b7a45?style=for-the-badge&logo=android&logoColor=white"></a>
  <a href="https://github.com/TheWorms/bru-tea/wiki"><img alt="Wiki : le guide illustré" src="https://img.shields.io/badge/Wiki-1f3a3d?style=for-the-badge"></a>
  <a href="https://github.com/TheWorms/bru-tea/wiki/Journal-des-versions"><img alt="Journal des versions" src="https://img.shields.io/badge/Journal%20des%20versions-1f3a3d?style=for-the-badge"></a>
  <a href="https://github.com/TheWorms/bru-tea/wiki/%C3%80-venir"><img alt="À venir" src="https://img.shields.io/badge/%C3%80%20venir-1f3a3d?style=for-the-badge"></a>
</p>

<p align="center"><a href="README.en.md">English version</a></p>

<img src="docs/captures/accueil.jpg" align="right" width="260" alt="L'accueil d'Infusion : la machine connectée, « Refaire », les favoris">

Infusion est une app Android **non officielle** pour la machine à thé BRU Maker One : lance un thé depuis ton
téléphone et suis-le jusqu'à la tasse, programme-le pour plus tard, garde ta liste de thés et envoie-la sur la machine.

### Ce qu'elle fait

- **Infuser** : la machine s'anime à l'écran, les feuilles dansent pendant l'infusion, une notification suit le thé
  app fermée. [→ Infuser](https://github.com/TheWorms/bru-tea/wiki/Infuser)
- **Programmer** : la machine lance le thé seule à l'heure choisie, même téléphone éloigné. [→ Minuteur](https://github.com/TheWorms/bru-tea/wiki/Minuteur)
- **Mes thés** : ta liste, avec les fiches et les photos d'une base publique de plusieurs centaines de thés.
  [→ Mes thés](https://github.com/TheWorms/bru-tea/wiki/Mes-th%C3%A9s)
- **La machine** : jusqu'à 10 thés envoyés sur elle, sa langue, ses unités, son heure. [→ Onglet Machine](https://github.com/TheWorms/bru-tea/wiki/Onglet-Machine)
- **Ses demandes** (eau, couvercle, tasse…) montrées tout de suite, avec bip et vibration.
  [→ Demandes de la machine](https://github.com/TheWorms/bru-tea/wiki/Demandes-de-la-machine)
- **Sans machine** : une machine simulée pour découvrir l'app. [→ Associer la machine](https://github.com/TheWorms/bru-tea/wiki/Associer-la-machine)
- **Sauvegarde** de tes thés dans un fichier, **widget** et raccourcis pour refaire le dernier thé.
  [→ Onglet Machine](https://github.com/TheWorms/bru-tea/wiki/Onglet-Machine)

[Toutes les fonctionnalités](https://github.com/TheWorms/bru-tea/wiki/Fonctionnalit%C3%A9s) · [Journal des versions](https://github.com/TheWorms/bru-tea/wiki/Journal-des-versions)

### À venir

- **Thé froid** et **eau chaude** ;
- **rinçage des feuilles**, **infusions multiples**, **tasse partagée** ;
- **réglages de la machine** : son, lumière, économiseur d'écran, rappel du couvercle.

Ces fonctions existent dans la machine ; chacune arrivera après un essai sur une vraie machine. [→ À venir](https://github.com/TheWorms/bru-tea/wiki/%C3%80-venir)

<br clear="right">

## Installer en 3 étapes

1. Sur ton téléphone (Android 13 ou plus récent), ouvre la **[dernière version](https://github.com/TheWorms/bru-tea/releases/latest)** et télécharge
   `Infusion.<version>.apk`.
2. Ouvre le fichier et autorise l'installation (l'app n'est pas sur le Play Store).
3. Dans l'app, onglet **Machine → Associer la machine**, téléphone près de la machine.

Ensuite, l'app se met à jour toute seule. Pas à pas : [Installer](https://github.com/TheWorms/bru-tea/wiki/Installer) et [Associer la machine](https://github.com/TheWorms/bru-tea/wiki/Associer-la-machine).

## Participer

- **Une idée, une demande, un bug ?** Ouvre une [issue](https://github.com/TheWorms/bru-tea/issues/new) : ce que tu voulais faire, ce qui s'est passé,
  la version de l'app et ton téléphone.
- **Une correction ou une nouveauté dans le code ?** Propose une [pull request](https://github.com/TheWorms/bru-tea/pulls).
- **Tes photos de thé pour la Théothèque.** La base de thés ([tea-db](https://github.com/TheWorms/tea-db)) cherche des photos : plus d'un tiers des
  fiches n'en a pas encore. Ouvre une [issue sur tea-db](https://github.com/TheWorms/tea-db/issues/new) avec ta photo, le nom du thé et ton accord pour
  la partager sous licence libre (CC BY 4.0). La bonne photo : en paysage, le thé sec avec la tasse infusée à côté,
  sans marque, emballage ni texte. [Voir le catalogue](https://theworms.github.io/tea-db/)
- **Tu aimes l'app ?** Partage le lien de ce dépôt à qui a une BRU Maker One.

Le détail : [Participer](https://github.com/TheWorms/bru-tea/wiki/Participer).

## Construire

Android SDK (compileSdk 36) et JDK 17 à 21 :

```bash
./gradlew assembleDebug          # APK de débogage
./gradlew testDebugUnitTest      # tests JVM (Robolectric)
```

`app/build/captures/` reçoit, après les tests, des captures des écrans principaux en français, en anglais et en allemand.

Une construction signée (`assembleRelease`) lit sa clé dans un fichier de propriétés hors du dépôt
(`infusion.releaseSigning`) ; sans lui, l'APK de version n'est pas signée.

## Données

Tout reste sur le téléphone (base Room, réglages DataStore, photos dans les fichiers privés de l'app).
L'app ne lit en réseau que la base de thés publique (tea-db) et ses mises à jour (Releases GitHub de ce dépôt).
Le détail : [règles de confidentialité](docs/confidentialite.md).

## Licence

MIT — voir [LICENSE](LICENSE). Infusion n'est ni écrite, ni soutenue, ni approuvée par BRU ; « BRU » et « Maker One »
appartiennent à leurs propriétaires.
