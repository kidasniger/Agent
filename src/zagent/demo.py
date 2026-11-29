"""Demo autonome de ZAgent : scenario complet sans cle API ni reseau.

La demo utilise le faux serveur GLM du dossier tests pour montrer :
  - la boucle agentique (read_file puis write_file puis reponse)
  - l'affichage console (outils, todos, diff de confirmation)
  - la confirmation d'ecriture en mode auto-accept

Usage : python -m zagent.demo   (ou : zagent-demo)
"""

from __future__ import annotations

import sys
import tempfile
from pathlib import Path


def run() -> int:
    # imports tardifs : la demo vit avec le paquet installe
    from .agent import Agent
    from .core.config import Config
    from .providers.client import ChatClient
    from .runtime import _render_stream
    from .ui import banner, dim, info, message_user
    from .uihooks import UIHooks

    # le faux serveur vit dans le dossier tests du depot
    sys.path.insert(0, str(Path(__file__).resolve().parent.parent.parent / "tests"))
    from fake_server import start_fake_server

    banner()
    info("demo autonome : aucun appel reseau externe, faux serveur GLM local")

    # projet temoin avec un bug a corriger
    tmp = Path(tempfile.mkdtemp(prefix="zagent-demo-"))
    (tmp / "calc.py").write_text(
        "def add(a, b):\n    return a - b  # bug volontaire\n", encoding="utf-8"
    )
    dim(f"projet temoin : {tmp}")

    server, base_url = start_fake_server()

    class DemoUI(UIHooks):
        """UI de demo : accepte les propositions en les annoncant."""

        def confirm_proposition(self, prop, root):
            from .ui import console, info as _info

            rel = prop.path
            try:
                rel = prop.path.relative_to(root)
            except ValueError:
                pass
            _info(f"proposition d'ecriture sur {rel} - acceptee (mode demo)")
            return True

    cfg = Config(provider="zai", model="glm-4.7")
    cfg.write_mode = "auto"  # pas d'interaction requise en demo
    agent = Agent(config=cfg, root=tmp, ui=DemoUI(), api_key="sk-demo")
    agent._client = ChatClient(base_url=base_url, api_key="sk-demo", model="glm-4.7")

    question = "corrige la fonction add dans calc.py"
    message_user(question)
    events = agent.run_turn(question)
    _render_stream(agent, events)

    # bilan
    contenu = (tmp / "calc.py").read_text(encoding="utf-8")
    dim(f"fichier apres intervention : {contenu.strip()!r}")
    executed = agent.toolbox.executed()
    for e in executed:
        dim(f"outil {e['name']} : {e['status']} en {e['ms']} ms")

    session_path = agent.save_session()
    dim(f"session enregistree : {session_path}")

    server.shutdown()
    server.server_close()

    from .ui import console

    console.print()
    info("demo terminee : installez le paquet et lancez zagent pour l'usage reel")
    return 0


if __name__ == "__main__":
    sys.exit(run())
