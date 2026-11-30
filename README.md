# ScanMobile

Appli Android perso pour **scanner des feuilles, les ranger, et envoyer le PDF directement dans un dossier du PC Windows**, en un appui, par le Wi-Fi de la maison, sans passer par le cloud ni par « Lien avec Windows ».

| Pages du brouillon | Retouche d'une page | Envoi | Historique |
|---|---|---|---|
| ![](docs/02-editeur.png) | ![](docs/03-page.png) | ![](docs/05-envoi.png) | ![](docs/06-accueil-historique.png) |

## Ce que fait l'appli

- **Scan** avec le scanner de documents de Google : détection automatique des bords, correction de la perspective et suppression des ombres et des doigts. Plusieurs pages à la suite, et import possible depuis la galerie.
- **Éditeur de pages** :
  - réordonner : appui long sur une page puis glisser ;
  - tourner à gauche ou à droite ;
  - rogner : déplacer les 4 coins sur les bords de la feuille, avec une loupe pour viser juste et correction de la perspective ;
  - remplacer : re-scanner une page ratée, qui prend la place de l'ancienne ;
  - **insérer des pages oubliées** juste après la page affichée ;
  - supprimer, avec « Annuler » juste après ;
  - ajouter des pages à la fin du document.
- **Nom du PDF** avant l'envoi, avec un **sous-dossier** facultatif (ex. `Cours/Maths`). Les dossiers déjà présents sur le PC sont proposés en raccourci, et le dossier est créé s'il n'existe pas.
- **Compression**, adaptée aux feuilles écrites à la main :
  - **Couleur** (par défaut) : garde les stylos de couleur, avec le papier blanchi et les ombres supprimées.
  - **Gris** : un peu plus léger, papier blanc uniforme.
  - **Noir & blanc** : le plus léger, quelques dizaines de ko par page.

  La taille exacte du PDF s'affiche avant l'envoi.
- **Envoi rapide** : les pages sont compressées en arrière-plan pendant que tu tapes le nom. Quand tu appuies sur « Envoyer au PC », il ne reste qu'à assembler le PDF et le copier. Le fichier apparaît dans l'Explorateur Windows en une ou deux secondes, sans jamais remplacer un PDF existant (il ajoute « (2) » au nom si besoin).
- **Rien n'est perdu** :
  - le brouillon est gardé si l'appli est fermée ;
  - si le PC est éteint, le PDF est gardé sur le téléphone et se renvoie depuis l'accueil ;
  - on peut aussi le « Partager » ailleurs (mail, Drive…).

> Pas d'OCR (reconnaissance de texte) : sur de l'écriture manuscrite, l'OCR intégré au téléphone donne de mauvais résultats. Claude lit directement les images des pages, donc ce n'est pas nécessaire.

---

## 1. Préparer le PC Windows (une seule fois)

### a) Partager le dossier

1. Choisis le dossier où tu ranges tes PDF (ton « grand dossier », ou crée par exemple `Documents\Scans`).
2. Clic droit sur le dossier → **Propriétés** → onglet **Partage** → **Partage avancé…**
3. Coche **Partager ce dossier**. Le **Nom du partage** (ex. `Scans`) est le nom à mettre dans l'appli.
4. **Autorisations** → sélectionne « Tout le monde » → coche **Modifier** dans la colonne « Autoriser » → **OK** → **OK**.
   (Seuls les comptes de ton PC avec leur mot de passe pourront s'y connecter.)

### b) Réseau en « Privé » et partage activé

1. **Paramètres** → **Réseau et Internet** → **Wi-Fi** → clique sur ton réseau → **Type de profil réseau : Privé**.
2. **Paramètres** → **Réseau et Internet** → **Paramètres réseau avancés** → **Paramètres de partage avancés** → dans **Réseaux privés**, active **Partage de fichiers et d'imprimantes**.

### c) Noter l'adresse IP du PC

Touche Windows → tape `cmd` → Entrée → tape `ipconfig` → note l'**Adresse IPv4** de la carte Wi-Fi (ex. `192.168.1.20`).

> 💡 Pour que cette adresse ne change jamais, réserve-la dans l'interface de ta box (Freebox, Livebox, Bbox, SFR… : rubrique « Bail DHCP statique », « IP fixe » ou « Réservation DHCP »).

### d) Identifiants

- **Compte Microsoft** (tu te connectes à Windows avec une adresse e-mail) : utilisateur = **ton adresse e-mail Microsoft**, mot de passe = **le mot de passe du compte Microsoft** (pas le code PIN).
- **Compte local** : son nom d'utilisateur et son mot de passe.

## 2. Installer l'appli sur le téléphone

1. Sur le S22+, ouvre **https://github.com/Maxime64XS/ScanMobileApp/releases/latest** (connecté à ton compte GitHub, car le dépôt est privé).
2. Télécharge le fichier `ScanMobile-1.0.X.apk` et ouvre-le.
3. Autorise l'installation d'applis inconnues pour ton navigateur quand Android le demande, puis **Installer**.
   Si Play Protect affiche « appli non vérifiée », choisis **Installer quand même** (c'est ton appli).

**Mises à jour** : à chaque modification poussée sur GitHub, une nouvelle version est construite automatiquement en quelques minutes. Télécharge le nouvel APK au même endroit et installe-le par-dessus : les réglages et l'historique sont conservés.

## 3. Configurer l'appli

Accueil → ⚙️ **Réglages** :

| Champ | Exemple |
|---|---|
| Adresse IP du PC | `192.168.1.20` |
| Nom du partage | `Scans` |
| Dossier dans le partage | vide (ou un sous-dossier fixe) |
| Utilisateur Windows | ton e-mail Microsoft ou ton nom de compte local |
| Mot de passe Windows | le mot de passe du compte (stocké chiffré sur le téléphone) |

Appuie sur **Tester** : l'appli se connecte, crée puis efface un petit fichier, et affiche le temps de connexion. Puis **Enregistrer**.

## 4. Utilisation

1. **Scanner des feuilles** → scanne toutes les pages → valide.
2. Dans l'éditeur, range et corrige les pages (appui long pour déplacer, touche une page pour la retoucher).
3. **Terminer** → tape le nom, choisis éventuellement un sous-dossier et la compression → **Envoyer au PC**.

## Sécurité

- **Le PDF ne sort jamais de la maison.** Il va directement du téléphone au PC par le Wi-Fi, sans passer par Internet ni par un serveur tiers. Si le dossier partagé est dans OneDrive, c'est ensuite OneDrive, sur le PC, qui l'envoie dans ton cloud Microsoft, comme n'importe quel fichier que tu y déposes.
- **Les échanges sont chiffrés** (SMB 3, comme entre deux PC Windows), et le mot de passe n'est jamais envoyé en clair.
- **Le mot de passe est chiffré sur le téléphone** avec le coffre-fort matériel d'Android (Keystore). Il n'est pas inclus dans les sauvegardes.
- **Le partage n'est accessible que sur le réseau de la maison.** Avec le profil « Privé », Windows ne l'ouvre pas sur un Wi-Fi public, et ta box ne l'expose pas sur Internet. N'ouvre jamais le port 445 dans la box.
- **Option :** pour que le PC refuse toute connexion non chiffrée à ce partage, tape dans un **Terminal (admin)** :
  ```
  Set-SmbShare -Name Scans -EncryptData $true
  ```

## Problèmes fréquents

| Message | Solution |
|---|---|
| *PC injoignable* | PC allumé et pas en veille ? Même Wi-Fi ? Réseau en « Privé » et partage de fichiers activé (étape 1b) ? Adresse IP changée (refais `ipconfig`) ? |
| *Identifiant ou mot de passe refusé* | Compte Microsoft : l'e-mail et le mot de passe Microsoft, pas le PIN. Si ça bloque encore, crée un compte local dédié (voir ci-dessous). |
| *Partage introuvable* | Le nom du partage doit être exactement celui de l'étape 1a. |
| *Accès refusé* | Autorisations du partage : « Modifier » doit être coché (étape 1a). |
| Le scanner met du temps la 1re fois | Normal : Android télécharge le module de scan de Google une fois. |

**Plan B : compte local dédié.** Si la connexion avec le compte Microsoft ne marche pas, ouvre un **Terminal (admin)** et tape (en choisissant ton mot de passe) :

```
net user scan TonMotDePasse /add
```

Dans les **Propriétés** du dossier, onglet **Sécurité** → **Modifier** → **Ajouter** → `scan` → coche **Modifier**. Dans l'appli, utilise alors l'utilisateur `scan`.

---

## Pour le développement

- Android natif en **Kotlin + Jetpack Compose**, `minSdk 26`, `targetSdk 36`.
- Scan : [ML Kit Document Scanner](https://developers.google.com/ml-kit/vision/doc-scanner) (Google Play Services).
- Envoi : [smbj](https://github.com/hierynomus/smbj) (SMB 2/3, signature compatible avec Windows 11).
- PDF : générateur maison (`pdf/PdfWriter.kt`). Les JPEG sont intégrés tels quels et les pages noir et blanc en 1 bit compressé. Le `PdfDocument` d'Android ré-encode les images sans perte, ce qui donne des fichiers énormes.

```
app/src/main/java/fr/scanmobile/
├── MainActivity.kt          lancement du scanner, partage
├── data/                    brouillon, historique, réglages (mot de passe chiffré via le Keystore)
├── imaging/                 compression des pages, suppression des ombres, rotation, recadrage
├── pdf/PdfWriter.kt         écriture du PDF
├── net/SmbUploader.kt       envoi vers le dossier partagé Windows
└── ui/                      écrans Compose + MainViewModel
```

### Construire et tester

```bash
./gradlew assembleRelease        # APK : app/build/outputs/apk/release/
./gradlew testDebugUnitTest      # tests (dont un parcours complet de l'appli avec Robolectric)
```

Le test `AppFlowTest` déroule tout le parcours sur PC, sans téléphone : import de pages, réordonnancement, rotation, recadrage, suppression, compression dans les 3 modes, envoi et historique. Il enregistre des captures d'écran dans `app/build/screenshots/`.

Pour tester aussi l'envoi SMB réel, lance un serveur Samba local et définis `SMB_TEST_HOST`, `SMB_TEST_SHARE`, `SMB_TEST_USER`, `SMB_TEST_PASSWORD` (et `SMB_TEST_DIR` pour vérifier les fichiers reçus).

### Signature

`app/signing/scanmobile.jks` est une clé de signature dédiée à cette appli perso, installée hors Play Store. Elle est versionnée pour que chaque build (local ou GitHub Actions) soit signé pareil et s'installe par-dessus la version précédente. Ne la réutilise pas pour une appli publiée sur le Play Store.
