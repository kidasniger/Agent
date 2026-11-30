# ZAgent v2.0.1 — Démarrage rapide Windows

## 1. Installer

1. Télécharge `ZAgent.exe` (installateur, ~110 Mo).
2. Double-clique dessus. Si Windows SmartScreen affiche « Windows a protégé votre ordinateur » (app non signée), clique sur **Informations complémentaires** → **Exécuter quand même**.
3. L'installateur propose le dossier d'installation (installation par utilisateur, dans `%LOCALAPPDATA%\ZAgent`).
4. **v2.0.1** : l'installateur crée maintenant le **raccourci bureau** et l'entrée **menu Démarrer** (groupe « ZAgent »).

## 2. Lancer

- Double-clique le raccourci **ZAgent** sur le bureau, ou :
- Menu **Démarrer → ZAgent → ZAgent**.

### Si ZAgent.exe affiche « Failed to launch JVM »

Ce message vient du lanceur : la JVM embarquée n'a pas démarré (le plus souvent : un **antivirus** a mis en quarantaine `java.exe` du dossier d'installation, ou l'installation a été endommagée). Trois solutions, dans l'ordre :

1. **Lanceur de secours** : double-clique `ZAgent-Secours.bat` (fourni à côté de l'installateur). Il démarre la JVM embarquée directement, en contournant le lanceur. Une fenêtre noire reste ouverte en arrière-plan — c'est normal.
2. **Exclusion antivirus** : ajoute une exclusion pour le dossier `%LOCALAPPDATA%\ZAgent` dans Windows Defender / ton antivirus, puis relance ZAgent.
3. **Réinstallation propre** : désinstalle ZAgent (Paramètres → Applications), relance `ZAgent.exe` **en tant qu'administrateur** (clic droit), réinstalle.

## 3. Mettre à jour

ZAgent vérifie les mises à jour au démarrage et depuis les Réglages : il télécharge le nouvel installateur et le lance. Tu peux aussi télécharger `ZAgent.exe` directement depuis les releases GitHub.

## 4. Version portable (sans installation)

`ZAgent-windows.zip` contient l'application complète : décompresse-le où tu veux et lance `ZAgent.exe` depuis le dossier décompressé (un JDK n'est pas requis, la JVM est embarquée).
