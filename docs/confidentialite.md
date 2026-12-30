# Règles de confidentialité d'Infusion

_En vigueur le 30 décembre 2026. [English version](privacy.md)_

Infusion est une app Android indépendante et non officielle, publiée par TheWorms, pour la machine à thé BRU Maker One.
Ces règles valent pour toutes ses versions, sur Google Play (`fr.theworms.infusion`) comme sur GitHub.

## En bref

**Infusion ne collecte aucune donnée.** Pas de compte, pas de statistiques, pas de publicité, pas de traceur, pas de
rapport de plantage. Rien n'est envoyé à TheWorms, rien n'est vendu ni partagé.

## Ce qui reste sur ton téléphone

- tes thés, tes favoris, tes notes et les photos que tu choisis ;
- tes réglages, l'infusion en cours et le minuteur ;
- le nom, l'adresse Bluetooth et la version de ta machine, pour s'y reconnecter ;
- un numéro tiré au hasard, propre à cette installation (voir « Bluetooth ») ;
- une copie de la base de thés publique.

Tout cela est dans l'espace privé de l'app, protégé par Android, et n'est pas inclus dans les sauvegardes en ligne du
téléphone. Android peut le recopier si tu transfères directement tes applis vers un nouveau téléphone.

**Sauvegarde** : si tu touches « Sauvegarder », l'app écrit un fichier là où tu le choisis, avec tes thés, tes notes, leurs
photos et tes options, mais ni le nom, ni l'adresse, ni la version de ta machine. Ce fichier n'est pas chiffré, et c'est toi
qui décides où il va : rangé dans un espace en ligne, il suit les règles de ce service. L'app ne l'envoie nulle part.
Supprimer Infusion ne l'efface pas.

**Effacer** : supprime un thé dans l'app, ou désinstalle Infusion pour tout effacer. Les thés déjà envoyés sur la machine y
restent ; ils se gèrent dans l'onglet Machine avant de désinstaller. Hors tes propres sauvegardes, il n'y a pas d'autre copie,
donc rien à demander à l'éditeur.

## Bluetooth

L'app cherche ta machine à thé et parle avec elle, et avec aucun autre appareil. Elle lui envoie les réglages et le nom
des thés, l'heure, la langue, les unités et le nom que tu lui donnes. Les machines récentes reçoivent aussi, avec chaque
infusion ou minuteur, un numéro tiré au hasard, propre à cette installation : il ne dit rien de toi ni du téléphone.
L'app n'utilise pas ta position et ne la déduit pas du Bluetooth.

## Internet

| Quand | Adresse | Pourquoi |
|---|---|---|
| à l'ouverture, et sur « Vérifier » | `raw.githubusercontent.com` | lire la base de thés publique |
| quand tu récupères un thé de la base, sur « Vérifier », et à l'ouverture si la base a changé ou s'il reste des photos à vérifier | `raw.githubusercontent.com` | télécharger ou vérifier les photos de tes thés qui en viennent |
| version de GitHub seulement | `api.github.com`, `github.com` et l'adresse de téléchargement de GitHub | chercher et télécharger les mises à jour |

La version de Google Play ne cherche pas de mise à jour elle-même : Google Play s'en charge.

Comme tout site, GitHub voit alors l'adresse Internet (IP) du téléphone et le fichier demandé, et applique
[ses propres règles](https://docs.github.com/fr/site-policy/privacy-policies/github-general-privacy-statement). L'app
n'y ajoute rien sur toi : ni ta liste, ni tes notes, ni tes photos. Les échanges sont chiffrés (HTTPS).

## Autorisations demandées

- **Appareils à proximité** (Bluetooth) : trouver la machine et lui parler ;
- **Notifications** : suivre l'infusion, prévenir quand le thé est prêt ou que la base a de nouveaux thés. Facultatif ;
- **Service au premier plan** : garder la liaison avec la machine pendant une infusion, app fermée ;
- **Internet** : la base de thés, voir plus haut ;
- **Vibration** : signaler une demande de la machine ou une infusion qui échoue, réglable dans l'onglet Machine ;
- **Installer des mises à jour** : version de GitHub seulement.

Tes photos et tes sauvegardes passent par le sélecteur d'Android : l'app ne voit que le fichier que tu choisis.

## Enfants

Infusion ne s'adresse pas aux enfants et ne collecte de données sur personne.

## Changements

Toute modification est publiée ici, avec sa date. L'historique complet est visible sur GitHub.

## Contact

Une question ou une demande : [ouvre un ticket sur GitHub](https://github.com/TheWorms/bru-tea/issues/new). Il est public :
n'y écris rien de personnel.
