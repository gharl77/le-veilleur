<p align="center"><img src="docs/images/logo.svg" width="112" alt="Logo du Veilleur"></p>

<h1 align="center">Le Veilleur</h1>

<p align="center">
Une horloge de chevet pour l'Amazon Echo Show 5 sous LineageOS, avec alarmes et boutons Home Assistant.<br>
<a href="README.md">English</a> · <b>Français</b>
</p>

<p align="center"><img src="docs/images/clock-fr.png" width="600" alt="Le Veilleur sur un Echo Show 5"></p>

## Fonctions

- **Horloge plein écran**, cinq styles : numérique, fin, analogique, segments et en lettres. Couleur, format 12 ou 24 heures, secondes et date au choix.
- **Prochaine alarme** dans le coin supérieur droit, seulement quand une alarme est programmée.
- **Alarmes** avec jours de répétition, rappel, volume progressif et arrêt automatique. Elles se règlent sur l'appareil ou depuis n'importe quel navigateur.
- **Home Assistant** : température et humidité de la pièce dans un coin. Touchez l'écran pour afficher jusqu'à 4 boutons de lumières et d'interrupteurs physiques.
- **Luminosité de l'écran**, avec un mode nuit qui la réduit sur une plage horaire.
- **Réglages web** accessibles par un nom sur votre réseau : `http://veilleur.local:8080`.
- **Mises à jour** vérifiées automatiquement sur GitHub, installées depuis la page web ou l'appareil.
- **Français et anglais** : automatique par défaut, ou au choix dans les réglages.

## Ce qu'il faut

- Un **Echo Show 5 (1re génération)** sous **LineageOS 18.1** (Android 11). Le Veilleur fonctionne aussi sur tout appareil Android 9 ou plus récent, mais il est conçu pour l'écran 960 × 480 de l'Echo Show 5.
- Un ordinateur avec **adb** ([Android platform tools](https://developer.android.com/tools/releases/platform-tools)) pour la première installation.
- Facultatif : un serveur **Home Assistant** sur le même réseau.

## Installation

1. Téléchargez `le-veilleur-<version>.apk` depuis la [dernière version publiée](https://github.com/gharl77/le-veilleur/releases/latest).
2. Branchez l'Echo Show (débogage USB activé), puis installez :
   ```bash
   adb install le-veilleur-2026.12.1.apk
   ```
3. Faites du Veilleur l'écran d'accueil, pour qu'il soit toujours affiché et revienne après un redémarrage :
   ```bash
   adb shell cmd package set-home-activity io.github.gharl77.leveilleur/.ClockActivity
   ```
   Vous pouvez aussi appuyer sur le bouton Accueil de l'appareil, choisir **Le Veilleur**, puis **Toujours**.
4. Touchez l'écran : l'adresse des réglages web s'affiche en bas à gauche.

## Utilisation

### Sur l'appareil

Touchez l'écran pour ouvrir le panneau :

- le **curseur ☀** en haut règle la luminosité. Il modifie la luminosité de jour, ou celle de nuit quand le mode nuit est actif ;
- les **boutons Home Assistant** allument ou éteignent vos lumières et interrupteurs ;
- **Alarmes** et **Réglages** ouvrent les réglages sur l'appareil ;
- l'adresse des réglages web s'affiche en bas à gauche.

Le panneau se masque après quelques secondes (10 par défaut).

Quand une alarme sonne, touchez **Rappel** ou **Arrêter**. Le volume monte progressivement, et l'alarme s'arrête d'elle-même après 10 minutes par défaut.

### Réglages web

Ouvrez `http://veilleur.local:8080` depuis un ordinateur ou un téléphone du même réseau. Si les noms en `.local` ne fonctionnent pas sur votre appareil (certains téléphones Android), utilisez l'adresse IP affichée sur l'horloge.

<p align="center"><img src="docs/images/web-fr.png" width="560" alt="Réglages web"></p>

La page compte cinq sections :

| Section | Ce qu'on y règle |
|---|---|
| **Affichage** | Style et couleur de l'heure, format 24 heures, secondes, date, luminosité et mode nuit |
| **Alarmes** | Ajouter, activer, nommer et répéter les alarmes ; volume, durée du rappel, arrêt automatique ; test de la sonnerie |
| **Home Assistant** | Adresse, jeton, capteurs de température et d'humidité, les 4 boutons |
| **Appareil** | Langue, nom sur le réseau, mot de passe de l'interface web |
| **Mises à jour** | Version installée et dernière version, vérification, installation, vérification automatique |

N'oubliez pas de cliquer sur **Enregistrer** en bas de la page.

### Home Assistant

1. Dans Home Assistant, ouvrez votre **profil → Sécurité → Jetons d'accès longue durée** et créez un jeton. Un compte administrateur n'est pas nécessaire.
2. Dans la section **Home Assistant**, entrez l'adresse (par exemple `http://192.168.1.10:8123`), collez le jeton, puis cliquez sur **Tester la connexion**.
3. Choisissez les capteurs de température et d'humidité. Tapez quelques mots pour chercher par nom ou par `entity_id`.
4. Choisissez jusqu'à 4 boutons. Seules les **lumières** et les **prises ou interrupteurs physiques** sont proposés : les interrupteurs sans appareil, les entités de configuration et les entités masquées sont exclus. Chaque bouton peut avoir un libellé et une icône.

Le jeton est conservé sur l'appareil seulement et n'est plus jamais affiché dans la page. Si vous changez l'adresse de Home Assistant, il faut entrer le jeton à nouveau.

### Nom sur le réseau

Dans **Appareil**, le nom sur le réseau (`veilleur` par défaut) donne l'adresse `http://<nom>.local:8080`. Utilisez des lettres, des chiffres et des tirets. Si vous avez plusieurs Echo Show, donnez un nom différent à chacun.

### Mot de passe de l'interface web

Par défaut, toute personne sur votre réseau peut ouvrir les réglages. Dans **Appareil → Sécurité de l'interface web**, définissez un mot de passe : les navigateurs le demanderont (n'importe quel nom d'utilisateur convient). Les réglages ouverts sur l'appareil lui-même n'en ont pas besoin.

## Mises à jour

Le Veilleur vérifie s'il existe une nouvelle version sur GitHub toutes les 6 heures (vous pouvez désactiver cette vérification). Quand une mise à jour est disponible, le panneau de l'appareil l'indique, et la section **Mises à jour** propose un bouton **Mettre à jour**.

Vous pouvez lancer la mise à jour depuis la page web ou depuis les réglages sur l'appareil :

1. La première fois, Android ouvre **Installer des applis inconnues**. Activez **Autoriser de cette source** pour Le Veilleur, revenez en arrière, puis relancez la mise à jour.
2. Le Veilleur télécharge la nouvelle version et vérifie qu'elle est signée par la même clé.
3. **Android demande une confirmation sur l'écran de l'appareil** : touchez **Installer**. Android ne permet pas à une application de se mettre à jour sans cette confirmation.

Après la mise à jour, Android affiche son propre lanceur ; appuyez sur Accueil pour revenir à l'horloge. Pour que Le Veilleur revienne de lui-même, cliquez sur **Autoriser sur l'appareil** dans la section **Mises à jour**, choisissez **Le Veilleur** dans la liste et activez **Autoriser l'affichage par-dessus d'autres applis**. C'est facultatif.

Vos réglages sont conservés lors des mises à jour.

### Numéros de version

Les versions suivent le format `année.mois.n` : `2026.12.1` est la première version publiée en décembre 2026, `2026.12.2` la deuxième. Le code de version Android vaut `année × 10000 + mois × 100 + n`, par exemple 20261201.

## Compiler depuis les sources

Il faut le JDK 17 et le SDK Android (plateforme 35).

```bash
git clone https://github.com/gharl77/le-veilleur.git
cd le-veilleur
./gradlew assembleRelease
```

L'APK se trouve dans `app/build/outputs/apk/release/`.

Pour signer avec votre propre clé, créez un fichier `keystore.properties` à la racine du projet. Il est ignoré par git.

```properties
storeFile=/chemin/vers/ma-cle.jks
storePassword=…
keyAlias=…
keyPassword=…
```

Sans ce fichier, la compilation est signée avec la clé de débogage. Android n'installe une mise à jour que si elle est signée par la même clé que l'application installée. Une version signée avec votre clé ne peut donc pas mettre à jour une version officielle, ni l'inverse ; désinstallez d'abord pour passer de l'une à l'autre.

### Publier une version

1. Changez `appVersion` dans `app/build.gradle.kts`, par exemple `2027.1.1`.
2. Compilez, puis publiez l'APK dans une version GitHub étiquetée `v2027.1.1` :
   ```bash
   ./gradlew assembleRelease
   cp app/build/outputs/apk/release/le-veilleur-2027.1.1-release.apk le-veilleur-2027.1.1.apk
   gh release create v2027.1.1 le-veilleur-2027.1.1.apk --title "Le Veilleur 2027.1.1" --notes-file notes.md
   ```

## Désinstaller

```bash
adb uninstall io.github.gharl77.leveilleur
```

## Réseau et vie privée

- Les réglages web utilisent le port **8080** (HTTP simple, sur votre réseau local). Le nom en `.local` est annoncé sur le port **5353** (mDNS).
- Le Veilleur ne se connecte qu'à votre serveur Home Assistant, ainsi qu'à `api.github.com` et `github.com` pour les mises à jour.
- Aucune donnée n'est envoyée ailleurs.

## Licence

[MIT](LICENSE)
