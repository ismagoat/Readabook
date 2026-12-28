# Readabook

*Every book you want, in your pocket !*

Readabook est une application Android pour lire des livres au format PDF dans de bonnes conditions : simple, rapide et pensée pour la lecture sur téléphone.

## Fonctionnalités

### Lecture
- **Import de PDF** depuis le gestionnaire de fichiers, ou via « Ouvrir avec » / « Partager » depuis une autre app.
- **Deux modes de lecture** :
  - **Pages** : le PDF tel quel, avec recadrage automatique des marges.
  - **Texte** : le texte est remis en forme pour l'écran, sans en-têtes ni numéros de page, avec taille, police et interligne réglables.
- **Taille du texte** : en mode Texte, on pince l'écran ou on passe par « Affichage ».
- **Lecture éclair** : les mots défilent un par un au centre de l'écran, avec une lettre rouge comme point fixe, de 100 à 1 000 mots par minute. En pause, le paragraphe réapparaît et on peut repartir de n'importe quel mot.
- **Zoom verrouillable** : on zoome une fois sur les pages à grandes marges, puis le défilement reste strictement vertical.
- **Thèmes de lecture** : Papier, Sépia, Crépuscule et Nuit.
- **Navigation** :
  - bande de miniatures pour se déplacer dans le livre ;
  - aller à une page précise, sommaire, signets ;
  - recherche dans le livre ;
  - bouton « Revenir à la page » après un saut.
- **Tourner les pages avec les touches de volume** (option).
- **Reprise automatique** à la dernière page lue.

### Surlignages et notes
- **Sélection de texte** dans les deux modes, avec poignées pour ajuster.
- **Surlignage** en quatre couleurs.
- **Citer** : envoie le passage sélectionné dans les notes, avec son numéro de page.
- **Bande de notes** : une fine bande colorée sur le bord de l'écran ouvre les notes du livre sans quitter la lecture. On peut la déplacer verticalement.
- **Notes du livre** : une note peut être rattachée à plusieurs pages (par exemple `12, 30-35`).
- **Onglet Notes** sur l'écran d'accueil : toutes les notes de tous les livres, avec recherche, groupes, fusion et suppression (avec annulation).

### Bibliothèque
- **Dossiers** pour ranger les livres.
- **Barre de recherche**.
- **Sélection multiple** pour déplacer, renommer ou supprimer des livres.

### Outils en ligne (facultatifs)
- **Traduire** : envoie la sélection à l'application Google Traduction, ou au site web si l'app n'est pas installée.
- **Demander à l'IA** : pose une question sur un passage ou sur le livre.
  - Par défaut, un service gratuit sans compte (Pollinations) est utilisé ; il est limité à environ une réponse toutes les 45 secondes.
  - On peut aussi saisir sa propre clé **OpenRouter** ou **DeepSeek** dans les réglages de la fenêtre IA.

## Confidentialité

- Les livres, notes et surlignages restent **sur le téléphone**, dans le stockage privé de l'application.
- L'accès Internet ne sert qu'aux fonctions « Demander à l'IA » et « Traduire », et seulement quand on les utilise.
- Une éventuelle clé d'API est enregistrée uniquement sur l'appareil.

## Configuration requise

- Android 15 (API 35) ou plus récent.

## Compiler le projet

### Prérequis
- JDK 17 ou plus récent.
- Le SDK Android, avec la plateforme 37.
- Créer `local.properties` à la racine avec le chemin du SDK, par exemple :

```properties
sdk.dir=C:/chemin/vers/Android/Sdk
```

### Version de développement

```bash
./gradlew assembleDebug
```

L'APK est produit dans `app/build/outputs/apk/debug/`.

### Version signée (release)

1. Créer une clé de signature :

   ```bash
   keytool -genkeypair -v -keystore app/ma-cle.keystore -alias ma-cle -keyalg RSA -keysize 2048 -validity 10000
   ```

2. Copier `keystore.properties.example` en `keystore.properties` et le remplir. Ce fichier n'est pas versionné.
3. Lancer :

   ```bash
   ./gradlew assembleRelease
   ```

L'APK signé est produit dans `app/build/outputs/apk/release/`. Sans `keystore.properties`, la version release est produite non signée.

### Tests

```bash
./gradlew testDebugUnitTest
```

## Technologies

- Kotlin
- Jetpack Compose et Material 3
- `PdfRenderer` d'Android pour l'affichage et la sélection
- [PdfBox-Android](https://github.com/TomRoush/PdfBox-Android) pour l'extraction du texte
