# Kamiro pour Android

> [English version](README.md)

Un explorateur de fichiers pour Android, avec les habitudes de [Kamiro pour Mac](https://github.com/matguitarist/Kamiro/blob/main/README.fr.md) et l’allure d’une app Pixel actuelle. Sans compte, sans publicité, sans pistage.

**[Télécharger Kamiro](https://github.com/matguitarist/KamiroAndroid/releases/latest/download/Kamiro.apk)** · Android 13 ou plus récent.

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/screenshots/home-dark.webp">
  <img src="docs/screenshots/home-light.webp" alt="L’accueil : recherche, fichiers récents, types, dossiers épinglés et stockage" width="240">
</picture> <picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/screenshots/icons-dark.webp">
  <img src="docs/screenshots/icons-light.webp" alt="Un dossier en icônes, avec des miniatures" width="240">
</picture> <picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/screenshots/places-dark.webp">
  <img src="docs/screenshots/places-light.webp" alt="Le panneau qui mène droit à un stockage, un serveur ou un dossier épinglé" width="240">
</picture>

## Fonctionnalités

- **De vrais Couper, Copier et Coller :** prenez des éléments dans plusieurs dossiers, collez-les où vous voulez, suivez le transfert, arrêtez-le, annulez-le. Les longues copies continuent écran éteint.
- **Deux dossiers côte à côte :** tournez le téléphone et faites glisser de l’un à l’autre.
- **Votre propre serveur :** Unraid, Windows ou un NAS de votre réseau (SMB 2 et 3), utilisé comme les dossiers du téléphone.
- **Les zips s’ouvrent comme des dossiers,** s’extraient n’importe où et se créent avec ou sans mot de passe.
- **Trouver :** cherchez dans tout le téléphone par nom, type, date et taille, ou filtrez un dossier en tapant.
- **Voir :** miniatures, aperçus d’images, de vidéos, de PDF, de Markdown et de texte, taille des dossiers, et ce qui remplit le stockage.
- **Une barre d’adresse** à toucher ou à remplir, des dossiers épinglés, et ☰ pour aller droit à l’un d’eux.
- **Une corbeille** qui garde les éléments supprimés 7, 30 ou 90 jours. Un serveur n’en a pas : Kamiro le dit, et demande avant d’y supprimer.
- Cartes SD et clés USB, renommage de plusieurs éléments à la fois, verrouillage de l’app, raccourcis clavier, clair et sombre, français et anglais.

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/screenshots/two-panes-dark.webp">
  <img src="docs/screenshots/two-panes-light.webp" alt="Deux dossiers côte à côte, téléphone tourné" width="720">
</picture>

## Installer

1. Téléchargez `Kamiro.apk` sur le téléphone et ouvrez-le. Android demande une fois d’autoriser les installations depuis votre navigateur.
2. Ouvrez Kamiro et activez **l’accès à tous les fichiers**. Sans lui, un explorateur ne peut pas montrer vos fichiers, et ils ne quittent jamais le téléphone sauf si vous les envoyez quelque part.

Kamiro n’est pas sur Google Play. Il demande à GitHub une fois par jour au plus s’il y a une nouvelle version, le dit sur l’accueil et l’installe quand vous le voulez ; vous pouvez le désactiver dans les réglages. À part cela et vos propres serveurs, il ne se connecte à rien. La version 1.2.2 ne le fait pas encore : prenez la suivante sur la [page des versions](https://github.com/matguitarist/KamiroAndroid/releases).

Play Protect peut dire qu’il ne connaît pas Kamiro et proposer de l’analyser. Dans certains pays, Android ajoute des étapes avant d’installer une app qui ne vient pas du Play Store.

Chaque version donne le SHA-256 de l’APK. Celui du certificat de signature est `67b7f71865aaeeae519719a07bb80e7d47e6d486e2c48b9125fe2047cf7fd79b`.

## Bon à savoir

- Kamiro est fait et utilisé sur des Pixel avec Android 17, et testé sur un émulateur Android 13. Les autres téléphones devraient convenir, mais n’ont pas été essayés : [dites-le-moi](https://github.com/matguitarist/KamiroAndroid/issues) si quelque chose ne va pas.
- Android ferme `Android/data` et `Android/obb` à tous les explorateurs, y compris celui-ci.
- Pas de comptes infonuagiques, pas de FTP, pas de RAR ni de 7z.

## Compiler

Il faut le JDK 21, le SDK Android et [AndroidLib](https://github.com/matguitarist/AndroidLib), que Kamiro cherche deux dossiers au-dessus de `android/` :

```zsh
git clone https://github.com/matguitarist/AndroidLib libraries/AndroidLib
git clone https://github.com/matguitarist/KamiroAndroid Kamiro
cd Kamiro/android && ./gradlew :app:assembleDebug :app:testDebugUnitTest
```

## Licence

[MIT](LICENSE). Les bibliothèques utilisées sont dans [docs/THIRD_PARTY.md](docs/THIRD_PARTY.md).
