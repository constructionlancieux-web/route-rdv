# Route RDV

Appli Android perso (Pixel 9a) :

- lit Google Agenda : un événement **avec un lieu** = un RDV, sans lieu = simple note (ignorée) ;
- calcule l'heure de départ avec le **trafic en temps réel** (TomTom), revérifie toutes les 15 min, puis 20 min avant et à l'heure du départ ;
- notification **« ⚠️ Bouchons : pars plus tôt »** (avec l'endroit du bouchon) et **« 🚗 Il est temps de partir »** ;
- dès que le téléphone se connecte en Bluetooth à la voiture : **Waze** se lance vers le prochain RDV (Google Maps si l'adresse n'est pas trouvée ou si Waze n'est pas installé).

Les radars et zones de contrôle sont signalés par Waze lui-même.

## Installer
L'APK est construit automatiquement par GitHub (onglet Actions) et publié dans **Releases → « Route RDV (dernière version) » → RouteRDV.apk**.
Ouvre ce lien sur le téléphone, installe (autoriser les « sources inconnues » pour Chrome), puis ouvre l'appli et fais les étapes 1 à 4.

## Clé TomTom (gratuite, sans carte bancaire)
developer.tomtom.com → créer un compte → *Dashboard* → copier la clé API → la coller dans l'appli (étape 3).
Gratuit jusqu'à 2 500 calculs par jour ; l'appli en utilise environ 20 à 60.
