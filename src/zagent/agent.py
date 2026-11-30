"""Boucle agentique : dialogue utilisateur -> modele -> outils -> reponse.

Le moteur orchestre une conversation multi-tours avec appel d'outils :
  1. envoi de l'historique au fournisseur
  2. si le modele demande des outils : execution securisee puis renvoi
     des resultats, et nouvelle iteration (hop)
  3. sinon : la reponse finale est affichee et le tour s'arrete

Chaque tour est limite par max_hops pour eviter les boucles infinies.
"""

from __future__ import annotations

import json
import sys
from dataclasses import dataclass, field
from pathlib import Path
from typing import Any, Iterator

from .core.config import Config
from .core.security import SecurityPolicy
from .core.session import Session
from .core.types import ProviderError, ToolCall
from .providers.client import ChatClient
from .tools.base import Toolbox, ToolContext, build_toolbox

SYSTEM_PROMPT = """Tu es ZAgent, un agent de code qui travaille dans le projet ouvert a la racine indiquee.
Regles de conduite :
- commence par lire les fichiers concernes avant de modifier quoi que ce soit
- pour corriger un bug, recherche les symboles avec search_in_files
- propose des modifications minimales et explique chaque changement
- apres chaque modification, execute les tests si le projet en a
- maintiens la liste de taches avec update_todos a chaque etape marquante
- reponds en francais de maniere concise et technique
- n'invente jamais un contenu de fichier : lis-le d'abord
"""

TOOL_CALLS_ROLE_NOTE = "tool_calls"


@dataclass
class TurnStats:
    """Bilan d'un tour d'agent."""

    hops: int = 0
    tools: int = 0
    tokens_in: int = 0
    tokens_out: int = 0
    errors: list[str] = field(default_factory=list)


class Agent:
    """Orchestrateur principal du logiciel."""

    def __init__(
        self,
        config: Config,
        root: Path,
        ui: Any,
        session: Session | None = None,
        api_key: str | None = None,
        client: ChatClient | None = None,
    ) -> None:
        self.config = config
        self.root = Path(root).resolve()
        self.ui = ui
        self.session = session or Session()
        self.api_key = api_key
        self._client = client

        self.policy = SecurityPolicy(
            root=self.root,
            read_mode=config.read_mode,
            write_mode=config.write_mode,
            shell_mode=config.shell_mode,
        )
        self.ctx = ToolContext(
            policy=self.policy,
            root=self.root,
            todos=[],
            propositions=[],
            confirm_handler=self._on_proposition,
        )
        self.toolbox: Toolbox = build_toolbox(self.ctx)
        self._pending_text = ""

        if not self.session.provider:
            self.session.provider = config.provider
        if not self.session.model:
            self.session.model = config.model
        if not self.session.root:
            self.session.root = str(self.root)

    # ---- client ----

    @property
    def client(self) -> ChatClient:
        if self._client is None:
            key = self.api_key or self.config.api_key()
            if not key:
                raise ProviderError(
                    "aucune cle API configuree (ZAI_API_KEY attendu en "
                    "variable d'environnement, voir README)"
                )
            self._client = ChatClient(
                base_url=self.config.base_url(),
                api_key=key,
                model=self.session.model or self.config.model,
            )
        return self._client

    # ---- interactions utilisateur ----

    def _on_proposition(self, prop) -> bool:
        return self.ui.confirm_proposition(prop, self.root)

    # ---- boucle principale ----

    def run_turn(self, user_input: str) -> Iterator[dict[str, Any]]:
        """Execute un tour complet, en yieldant des evenements pour l'UI.

        Evenements :
          {"event": "tool_start", "name": ...}
          {"event": "tool_done", "name": ..., "ok": bool, "detail": str}
          {"event": "delta", "text": ...}
          {"event": "usage", "in": n, "out": n}
          {"event": "turn_end", "stats": TurnStats}
          {"event": "error", "message": ...}
        """
        self.session.append({"role": "user", "content": user_input})
        if not self.session.title:
            self.session.title = user_input[:60]

        stats = TurnStats()
        messages = self._build_messages()
        stop = False

        for hop in range(self.config.max_hops):
            if stop:
                break
            stats.hops = hop + 1
            calls: list[ToolCall] = []

            try:
                for event in self.client.chat(
                    messages=messages,
                    tools=self.toolbox.schemas(),
                    temperature=self.config.temperature,
                    stream=True,
                ):
                    etype = event.get("type")
                    if etype == "delta":
                        self._pending_text += event["text"]
                        yield {"event": "delta", "text": event["text"]}
                    elif etype == "usage":
                        stats.tokens_in += int(event.get("prompt", 0))
                        stats.tokens_out += int(event.get("completion", 0))
                        yield {"event": "usage", "in": stats.tokens_in, "out": stats.tokens_out}
                    elif etype == "tool_calls":
                        calls = [ToolCall.from_api(c) for c in event["calls"]]
            except ProviderError as exc:
                stats.errors.append(str(exc))
                yield {"event": "error", "message": str(exc)}
                break

            if calls:
                assistant_msg = {
                    "role": "assistant",
                    "content": None,
                    "tool_calls": [
                        {
                            "id": c.id,
                            "type": "function",
                            "function": {
                                "name": c.name,
                                "arguments": json.dumps(
                                    c.arguments, ensure_ascii=False
                                ),
                            },
                        }
                        for c in calls
                    ],
                }
                self.session.append(assistant_msg)
                messages.append(assistant_msg)
                for call in calls:
                    yield {"event": "tool_start", "name": call.name}
                    result = self.toolbox.execute(call)
                    stats.tools += 1
                    yield {
                        "event": "tool_done",
                        "name": call.name,
                        "ok": result.ok,
                        "detail": result.content.splitlines()[0][:120] if result.content else "",
                    }
                    self.session.append(result.to_api())
                    messages.append(result.to_api())
                continue  # nouveau hop : le modele reagit aux resultats

            # reponse texte finale
            final_text = self._pending_text
            self._pending_text = ""
            if final_text:
                self.session.append({"role": "assistant", "content": final_text})
            break

        self.session.compact_context()
        yield {"event": "turn_end", "stats": stats}

    # ---- helpers ----

    def _build_messages(self) -> list[dict[str, Any]]:
        """Messages envoyes au fournisseur : systeme + historique + garde au fil."""
        msgs: list[dict[str, Any]] = [
            {
                "role": "system",
                "content": SYSTEM_PROMPT
                + f"\nrepertoire du projet : {self.root}"
                + f"\nfournisseur : {self.config.provider}",
            }
        ]
        history = self.session.as_api()
        msgs.extend(history)
        return msgs

    # ---- mode repli ----

    def switch_model(self, model_id: str) -> None:
        """Change de modele pour la suite de la session."""
        self.session.model = model_id
        if self._client is not None:
            self._client.model = model_id

    def save_session(self) -> Path | None:
        self.session.save(self.config.history_root())
        return self.config.history_root() / f"{self.session.id}.json"
