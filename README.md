# Gebus 🚌

<img src="docs/screenshots/icone-app.png" width="120">

Une app Android simple et rapide pour les bus et trams de Genève.

> App non officielle, sans lien avec les Transports Publics Genevois (TPG).
> Données : [transport.opendata.ch](https://transport.opendata.ch) (horaires en temps réel),
> [open data TPG](https://opendata.tpg.ch) (arrêts, quais et lignes par quai, `tools/build_stops.py`
> et `tools/build_quays.py`). Fond de carte © OpenFreeMap / [contributeurs OpenStreetMap](https://www.openstreetmap.org/copyright).

<p>
<img src="docs/screenshots/0-accueil.png" width="180">
<img src="docs/screenshots/1-departs.png" width="180">
<img src="docs/screenshots/2-suivi-course.png" width="180">
<img src="docs/screenshots/3-itineraire.png" width="180">
<img src="docs/screenshots/4-favoris.png" width="180">
<img src="docs/screenshots/5-trajet-intelligent.png" width="180">
<img src="docs/screenshots/7-lignes-proches.png" width="180">
<img src="docs/screenshots/8-fiche-horaire.png" width="180">
<br><img src="docs/screenshots/9-widget.png" width="360">
</p>

## Fonctions

- **Proches** : les arrêts autour de toi et leurs prochains départs, en temps réel (retards, suppressions).
  Vue **Lignes** : chaque ligne et direction depuis l'arrêt le plus proche, avec les 3 prochains passages.
- **Rentrer 🏠** en un tap : itinéraire de ta position jusqu'à chez toi (ou un autre de tes lieux).
- **Fiche horaire** : tous les passages d'une ligne à un arrêt, heure par heure, pour n'importe quel jour.
- **Widget Autour de moi** : les départs de l'arrêt le plus proche de ta position.
- **Widget Trajet du jour** : le matin les départs de ton arrêt près de chez toi, le soir ceux du travail (heure de bascule réglable).
- **Widget** d'écran d'accueil : départs de tes arrêts favoris (touche le nom pour changer d'arrêt),
  ou ton trajet intelligent pendant sa plage horaire.
- **Tableau des départs** : rafraîchi automatiquement toutes les 30 s, filtre par ligne, arrêt en favori ⭐.
- **Suivi d'une course** : tous les arrêts de la course, avec la position estimée du véhicule sur une carte.
- **Carte** : tous les arrêts, et leurs départs d'un simple toucher.
- **Itinéraire** A → B : depuis un arrêt, une adresse ou ta position, pour partir ou arriver à une heure donnée.
- **Favoris** et **trajets intelligents** :
  - tu enregistres tes lieux (🏠 Maison, 💼 Travail…) ;
  - tu crées un trajet, par ex. Maison → Travail, du lundi au vendredi entre 7h00 et 8h30 ;
  - au début de la plage, l'app vérifie une seule fois si tu es bien au départ, puis t'envoie une
    notification avec tes prochains départs, mise à jour toutes les ~15 min ;
  - une carte « Suggestion » apparaît en haut de l'onglet Favoris.

Tes lieux et tes favoris restent sur ton téléphone, ils ne sont envoyés nulle part.

## Données

- [transport.opendata.ch](https://transport.opendata.ch/docs.html) : départs, courses et itinéraires
  avec le temps réel de la plateforme nationale (opentransportdata.swiss). Gratuit, sans clé.
- [opendata.tpg.ch](https://opendata.tpg.ch/explore/dataset/arrets/) : la liste officielle des arrêts TPG,
  embarquée dans l'app (`app/src/main/assets/tpg_stops.json`, régénérée avec `tools/build_stops.py`).
- Couleurs des lignes : celles de tpg.ch (relevé repris de [Kaichitv/tpg-go](https://github.com/Kaichitv/tpg-go)).
- Fond de carte : [OpenFreeMap](https://openfreemap.org) / © contributeurs OpenStreetMap, via MapLibre.

⚠️ La position GPS réelle des véhicules n'est pas publique en Suisse. La position affichée est
**estimée** à partir des horaires en temps réel de chaque arrêt.

## Installer l'APK

Chaque push lance la compilation (onglet **Actions**). L'APK est publié dans **Releases** :
ouvre la dernière release depuis ton téléphone, télécharge `app-release.apk` et installe-le.
Android te demandera d'autoriser l'installation depuis ton navigateur.

## Compiler soi-même

Avec Android Studio (ouvrir le dossier), ou en ligne de commande avec JDK 17 :

```bash
./gradlew assembleRelease
```

Tests : `./gradlew testDebugUnitTest` (logique) ; `-Plive` pour les tests sur l'API réelle et
les captures d'écran (Robolectric, enregistrées dans `docs/screenshots/`).

Stack : Kotlin, Jetpack Compose (Material 3), Retrofit + kotlinx.serialization, DataStore,
WorkManager, MapLibre, Play Services Location.
