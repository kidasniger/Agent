# ZAgent

Agent de code pour Windows, propulse par GLM via l'API z.ai, en deux formes :
une **application de bureau** (`ZAgent.exe`, fenetre native, aucune
installation) et une **ligne de commande** Python. Logiciel libre sous licence
MIT, sans emoji ni dependance exotique.

## Apercu

ZAgent ouvre votre dossier de projet, discute avec le modele GLM et agit dedans :
il lit les fichiers, cherche du code, propose des correctifs avec un diff unifie
a confirmer, execute les tests et tient une liste de taches visible. Les sessions
sont enregistrees sur disque et reprendables ; le contexte est compacte
automatiquement quand l'historique devient trop long.

```
> corrige la fonction add dans calc.py
[read_file] OK fichier : calc.py (2 lignes)
[write_file] OK fichier mis a jour : calc.py (2 lignes)

Le fichier calc.py a ete corrige : la fonction add retourne desormais la somme
de a et b.
```

## Application de bureau (ZAgent.exe)

L'application de bureau reproduit la console a l'identique dans une fenetre
native : memes ecrans (discussion, sessions, outils, journal, parametres,
a propos), memes libelles, memes confirmations avec diff, memes commandes
locales (`/taches`, `/stats`, `/modele`, `/aide`, `/quitter`). Le moteur Go
embarque est un port fidele du moteur Python (memes outils, meme politique
de securite, meme format de sessions sur disque).

- un seul fichier `ZAgent.exe`, ~7 Mo, aucune installation ni DLL a copier ;
  le rendu utilise WebView2 (Edge), preinstalle sur Windows 10 et 11
- telechargement : page Releases du depot GitHub
- lancement : double-clic (le projet ouvert est le dossier courant) ou
  `ZAgent.exe` depuis le dossier de votre projet pour l'ouvrir en racine
- la cle API se regle dans l'ecran parametres (stockee dans
  `%APPDATA%\zagent\keys.json`, jamais dans config.json) ou reste la
  variable d'environnement `ZAI_API_KEY`
- code source : dossier `desktop/` (Go 1.23, sans CGO, cross-compile depuis
  Linux) ; `go test ./...` y passe 60 tests, dont le pont HTTP et un
  fournisseur mock

## Installation (ligne de commande)

### Prerequis

- Windows 10 ou 11
- Python 3.10 ou plus recent, coche "Add python.exe to PATH" a l'installation
- une cle API sur https://z.ai (offre gratuite suffisante)

### Mise en place (PowerShell)

```powershell
git clone https://github.com/kidasniger/Agent.git
cd Agent
python -m venv .venv
.venv\Scripts\Activate.ps1
pip install -e .
zagent --version
```

Le script `scripts\install.ps1` fait tout cela en une commande :

```powershell
powershell -ExecutionPolicy Bypass -File scripts\install.ps1
```

### Cle API

La cle ne va jamais dans un fichier du depot. Deux solutions :

1. variable d'environnement permanente (recommande) :

```powershell
setx ZAI_API_KEY "votre-cle"
```

2. stockage chiffre de Windows, dans le magasin de la session utilisateur :

```powershell
[Environment]::SetEnvironmentVariable("ZAI_API_KEY", "votre-cle", "User")
```

Puis rouvrez le terminal pour que la variable soit visible. La commande
`zagent key` permet aussi de poser la cle de maniere interactive ; elle est
ecrite chiffree via DPAPI (facultatif si vous preferez la variable d'env).

## Utilisation

Session interactive dans le dossier courant :

```powershell
cd C:\projets\mon-logiciel
zagent
```

Question unique sans interaction :

```powershell
zagent ask "explique la fonction main de src/app.py"
```

Options utiles :

| option | effet |
| --- | --- |
| `--model glm-4.7-flash` | surcharge le modele pour l'execution |
| `--provider groq` | change de fournisseur pour l'execution |
| `--root C:\projets\x` | pointe un autre dossier projet |
| `--auto` | auto-accept des ecritures et commandes (debride) |

### Commandes locales (dans la session)

| commande | effet |
| --- | --- |
| `/aide` | liste des commandes locales |
| `/taches` | affiche la liste de taches tenue par l'agent |
| `/stats` | modele courant et journal des appels d'outils |
| `/modele` | liste les modeles ; `/modele ID` change en live |
| `/quitter` | termine la session |

### Sessions

```powershell
zagent sessions          # liste des sessions enregistrees
zagent resume <id>       # reprend une session (historique renvoye au modele)
```

### Configuration

```powershell
zagent config --show
zagent config --set model glm-4.7-flash
zagent config --set write_mode auto
```

Cle configuree dans `%APPDATA%\zagent\config.json`. Valeurs reconnues :
`provider`, `model`, `temperature`, `max_hops`, `read_mode`, `write_mode`,
`shell_mode`. Les modes acceptent `auto`, `confirm`, `deny`.

## Securite

- tout chemin propose par le modele est resol puis confine a la racine du
  projet : aucune ecriture hors du dossier ouvert
- `.git`, `node_modules`, `__pycache__`, `.venv` ne sont jamais modifies
- commandes destructrices refusees avant execution : `format`, `diskpart`,
  `reg`, `shutdown`, `taskkill`, `powershell -EncodedCommand`,
  `rm -rf /`...
- par defaut, chaque ecriture de fichier et chaque commande shell affichent
  un diff ou la commande exacte et demandent `o` / `n` / `t` (oui, non, oui
  pour ce tour seulement)
- le systeme de repli bascule sur un modele de secours en cas de surcharge
  du fournisseur principal

## Fournisseurs

z.ai (GLM) est le fournisseur par defaut ; OpenRouter, Groq et NVIDIA NIM sont
pre-cablees (cle dans `OPENROUTER_API_KEY`, `GROQ_API_KEY`, `NVIDIA_API_KEY`
respectivement, ou `zagent key --provider groq`).

## Demonstration sans cle

Un scenario complet tourne hors ligne contre un faux serveur GLM embarque :

```powershell
python -m zagent.demo
```

## Tests

```powershell
pip install -e .[dev]
pytest
```

62 tests couvrent la securite, les outils, la session, le client SSE et un
bout en bout complet (lecture, ecriture confirmee, reponse finale).

## Architecture

```
desktop/                       application de bureau (Go, sans CGO)
  cmd/zagent-desktop/          fenetre native WebView2 (+ variante dev navigateur)
  internal/
    agent/        boucle agentique : modele -> outils -> modele -> reponse
    bridge/       serveur HTTP local : pont UI <-> noyau (SSE, confirmations)
    provider/     client HTTP/SSE OpenAI-compatible + repli de modele
    security/     confinement de chemins, commandes, modes de permission
    session/      historique persiste et compaction de contexte
    tools/         7 outils + diff unifie (identiques au Python)
    ui/            page HTML/CSS/JS embarquee dans le binaire
    mock/          faux fournisseur SSE pour tests et demo
src/zagent/                    ligne de commande (Python)
  cli.py           point d'entree, sous-commandes
  runtime.py       boucles ask et interactive, rendu des evenements
  agent.py         boucle agentique (reference du port Go)
  ui.py            rendu rich : diffs, todos, confirmations
  uihooks.py       pont agent -> interface
  demo.py          scenario autonome hors ligne
  core/
    types.py       ToolCall, ToolResult, exceptions
    security.py    confinement de chemins, commandes, modes de permission
    config.py      configuration et registre des fournisseurs
    session.py     historique persiste et compaction de contexte
  providers/
    client.py      client HTTP/SSE OpenAI-compatible + repli de modele
  tools/
    base.py        7 outils : read_file, write_file, edit_file, list_dir,
                   search_in_files, run_command, update_todos
tests/ (Python)                 62 tests
desktop/internal/** (Go)       60 tests + race detector
  faux GLM en SSE pour les tests et la demo
```

## Limites connues

- la recherche `search_in_files` traverse tout le projet hors dossiers
  protages mais reste lineaire : tres grands depots a prevoir avec un `glob`
- pas d'annulation d'ecriture une fois confirmee (le fichier d'origine peut
  etre retrouve dans git si le projet en est un)
- pas de parallelisme d'outils : les appels s'executent dans l'ordre demande
  par le modele

## Licence

MIT - voir [LICENSE](LICENSE).
