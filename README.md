# ScanMobile

Appli Android perso pour **scanner des feuilles, ranger les pages, et envoyer le PDF au PC** avec Lien avec Windows (ou toute autre appli : mail, Drive…).

| Accueil et derniers PDF | Envoi en un appui | Rogner avec détection |
|---|---|---|
| ![](docs/06-accueil-historique.png) | ![](docs/09-envoi-un-appui.png) | ![](docs/10-rogner-detection.png) |

## Ce que fait l'appli

- **Scan rapide** avec le scanner de l'appli :
  - la caméra reste ouverte et le contour de la feuille s'affiche en bleu en direct. Il est trouvé à partir des **bords droits de la feuille** (écarts de luminosité et de couleur), ce qui marche aussi sur une table claire ; les lignes d'un cahier ne sont pas confondues avec le bord ;
  - chaque photo est recadrée automatiquement en arrière-plan : on enchaîne les pages sans écran intermédiaire ;
  - **Terminer** mène aux pages pour vérifier et corriger ;
  - option **Auto** : la photo part toute seule dès que la feuille ne bouge plus (retire la feuille et pose la suivante) ;
  - **Lampe** pour les endroits sombres.
- **Scanner Google** toujours disponible (bouton « Google » dans la caméra, ou lien sur l'accueil) : recadrage page par page, ombres et doigts effacés, import depuis la galerie.
- **Importer un PDF ou des photos** venant d'une autre appli (autre scanner, Fichiers, galerie), pour continuer comme si tu l'avais scanné :
  - bouton **Importer un PDF ou des photos** sur l'accueil (ou **Importer** dans l'éditeur) ;
  - ou depuis l'autre appli : **Partager → ScanMobile**, ou **Ouvrir avec → ScanMobile** pour un PDF ;
  - un PDF est découpé en pages et son nom est repris ; les photos sont remises droites et recadrées sur la feuille ;
  - s'il y a déjà un brouillon, les pages s'ajoutent à la fin.
- **Filtres** par page : **Original**, **Amélioré** (papier blanc, ombres effacées, couleurs gardées), **Gris**, **Noir & blanc**. Les nouveaux scans reçoivent le dernier filtre choisi (Amélioré au départ). L'original est toujours gardé : on peut changer d'avis sans perte.
- **Éditeur de pages** :
  - **Sélectionner** : coche plusieurs pages (ou « Toutes ») puis tourne-les, change leur filtre ou supprime-les d'un coup ;
  - réordonner : appui long sur une page puis glisser ;
  - tourner à gauche ou à droite ;
  - **rogner**, avec **détection automatique de la feuille** : les 4 coins se placent tout seuls, avec une loupe pour ajuster et correction de la perspective ;
  - **insérer des pages oubliées** juste après la page affichée ;
  - remplacer une page ratée en la re-scannant ;
  - supprimer, avec « Annuler » juste après ;
  - ajouter des pages à la fin.
- **Compression** du PDF :
  - **Couleur** (par défaut) : les pages telles qu'affichées (avec leur filtre) ;
  - **Gris** : plus léger, papier blanchi ;
  - **Noir & blanc** : le plus léger, quelques dizaines de ko par page.

  La taille exacte du PDF s'affiche avant l'envoi.
- **Envoi** par le menu de partage d'Android. La 1re fois, choisis **Lien avec Windows** : l'appli s'en souvient, et les fois suivantes le bouton devient **« Envoyer vers l'ordinateur »** en un appui. « Autre application… » reste disponible.
- **Derniers PDF** :
  - chaque PDF a sa miniature ;
  - toucher un PDF ouvre son **aperçu** (toutes les pages) ;
  - depuis l'aperçu : **Modifier** (le PDF rouvre dans l'éditeur, la nouvelle version remplace l'ancienne), **Envoyer** ou **Supprimer**.
- **Rien n'est perdu** : le brouillon est gardé si l'appli est fermée.

## Installer sur le téléphone

1. Sur le téléphone, ouvre **https://github.com/Maxime64XS/ScanMobileApp/releases/latest** (connecté à GitHub, car le dépôt est privé).
2. Télécharge `ScanMobile-1.0.X.apk` et ouvre-le.
3. Autorise l'installation d'applis inconnues pour le navigateur, puis **Installer** (ou **Mettre à jour**).
   Si Play Protect prévient, choisis **Installer quand même**.

**Mettre à jour** : menu ⋮ de l'accueil → **Mise à jour**. Il affiche la version installée et ouvre la page de téléchargement. Installe le nouvel APK **par-dessus** l'ancien : tes PDF, ton brouillon et tes réglages sont conservés, car toutes les versions sont signées avec la même clé. **Ne désinstalle pas** l'appli avant, ça effacerait tout.

## Conseils pour un contour bien détecté au scan

- Un **fond différent de la feuille** aide toujours (table foncée, classeur). Sur une table claire, le scan rapide se repère aux bords droits de la feuille : garde les 4 bords dans l'image, bien éclairés. Si rien n'est trouvé, la page est gardée entière et tu peux la rogner ensuite.
- **Bonne lumière**, sans ton ombre sur la feuille. Tiens le téléphone bien à plat au-dessus.
- Dans le scanner de Google, après la photo, le bouton **Rogner** permet d'ajuster les coins **sur la photo complète**. C'est le meilleur moment pour corriger un mauvais contour.
- Si le scanner a laissé un bout de table autour de la feuille, **Rogner** dans ScanMobile détecte la feuille tout seul.

---

## Pour le développement

- Android natif en **Kotlin + Jetpack Compose**, `minSdk 26`, `targetSdk 36`. L'appli n'utilise pas Internet.
- Scan : [ML Kit Document Scanner](https://developers.google.com/ml-kit/vision/doc-scanner) (Google Play Services).
- PDF : générateur maison (`pdf/PdfWriter.kt`). Les JPEG sont intégrés tels quels et les pages noir et blanc en 1 bit compressé. Aperçu et réouverture des anciens PDF avec le `PdfRenderer` d'Android.
- Envoi : menu de partage d'Android. L'appli choisie est retenue via `Intent.createChooser(…, IntentSender)` (`share/ShareTargets.kt`), puis appelée directement les fois suivantes.

```
app/src/main/java/fr/scanmobile/
├── MainActivity.kt          scanner, menu de partage, envoi direct
├── data/                    brouillon, historique (PDF + miniature + pages d'origine), réglages
├── imaging/                 compression, ombres, rotation, recadrage, détection de la feuille, photos de la caméra, lecture de PDF
├── pdf/PdfWriter.kt         écriture du PDF
├── share/                   mémorisation de l'appli de partage
└── ui/                      écrans Compose (dont la caméra CameraX) + MainViewModel
```

### Construire et tester

```bash
./gradlew assembleRelease        # APK : app/build/outputs/apk/release/
./gradlew testDebugUnitTest      # tests, dont un parcours complet de l'appli avec Robolectric
```

`AppFlowTest` déroule tout le parcours sur PC, sans téléphone : import, retouches, insertion, compression, 1er envoi par le menu de partage, mémorisation de Lien avec Windows, modification d'un PDF récent, envoi en un appui, détection de la feuille. `ImportFlowTest` vérifie l'import de photos partagées (remises droites, recadrées, dans l'ordre). `CameraFlowTest` vérifie le scan rapide : photos à la suite, recadrage automatique, ordre des pages, insertion et remplacement. Les captures d'écran sont dans `app/build/screenshots/`.

### Signature

`app/signing/scanmobile.jks` est une clé dédiée à cette appli perso, installée hors Play Store. Elle est versionnée pour que chaque build s'installe par-dessus le précédent. Ne la réutilise pas pour une appli publiée sur le Play Store.
