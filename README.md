# Infusion

*[English version](README.en.md)*

**Infusion** est une app Android **non officielle** pour piloter en Bluetooth la machine à thé
**BRU Maker One**. Elle n'est ni écrite, ni soutenue, ni approuvée par BRU ; « BRU » et « Maker One »
appartiennent à leurs propriétaires.

## Télécharger

Android 13 ou plus récent, avec Bluetooth LE.

**[Dernière version](https://github.com/TheWorms/bru-tea/releases/latest)** : installe le fichier
`Infusion.<version>.apk` (Android demande d'autoriser l'installation d'applis depuis le navigateur).
Ensuite, l'app propose ses mises à jour : la première demande d'autoriser Infusion à installer des
applis, puis une confirmation d'Android ; les suivantes s'installent sans confirmation.

## Ce qu'elle fait

- Accueil : la machine (état, demandes de la machine en clignotant, « Refaire », mode manuel), les favoris.
- Thés : sa propre liste (photo, réglages, notes), avec suggestions et fiches reprises d'une base publique
  de thés (dépôt [TheWorms/tea-db](https://github.com/TheWorms/tea-db), voir `docs/base-thes.md`).
- Infusion depuis le téléphone, suivie à l'écran et en notification, y compris app fermée.
- Minuteur : programmer un thé à une heure choisie ; la machine le garde et démarre seule, même
  téléphone éloigné. L'accueil montre le thé programmé et permet de l'annuler.
- Machine : jusqu'à 10 thés synchronisés sur la machine (seulement sur demande), nom de la machine, langue
  (français, anglais) et unités, heure.
- Pas de mise à jour du firmware de la machine : elle reste réservée à l'app officielle.

Le protocole Bluetooth de la machine est implémenté dans `app/src/main/java/fr/theworms/infusion/ble/`.

## Captures

| Thés | Modifier un thé | Infuser |
|:---:|:---:|:---:|
| <img src="docs/captures/thes.jpg" width="240" alt="Liste des thés"> | <img src="docs/captures/modifier.jpg" width="240" alt="Modifier un thé, suggestions de la base"> | <img src="docs/captures/infuser.jpg" width="240" alt="Infusion en mode manuel"> |

| Machine | Réglages |
|:---:|:---:|
| <img src="docs/captures/machine.jpg" width="240" alt="Thés synchronisés sur la machine"> | <img src="docs/captures/reglages.jpg" width="240" alt="Réglages de la machine et de l'app"> |

| Infuser ou programmer | Minuteur |
|:---:|:---:|
| <img src="docs/captures/minuteur-infuser.jpg" width="240" alt="Infuser maintenant ou programmer le thé"> | <img src="docs/captures/minuteur-programmer.jpg" width="240" alt="Choix de l'heure de départ du minuteur"> |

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
