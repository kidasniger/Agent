"""Test de bout en bout : agent complet contre le faux serveur GLM.

Scenario programme dans fake_server.py :
  appel 1 -> read_file(calc.py)
  appel 2 -> write_file(calc.py, contenu corrige)
  appel 3 -> reponse finale texte
Le mode auto confirme les ecritures : le test verifie le fichier ecrit,
l'historique complet et les messages conformes a l'API.
"""

from __future__ import annotations

from pathlib import Path

import pytest

from tests.fake_server import start_fake_server
from zagent.agent import Agent
from zagent.core.config import Config
from zagent.core.types import ProviderError
from zagent.uihooks import UIHooks


class AutoUI(UIHooks):
    """UI de test : accepte tout, capture les propositions."""

    def __init__(self):
        self.propositions = []

    def confirm_proposition(self, prop, root):
        self.propositions.append(prop)
        return True


@pytest.fixture()
def fake(tmp_path: Path):
    server, base_url = start_fake_server()
    cfg = Config(provider="zai", model="glm-4.7")
    cfg.write_mode = "confirm"  # confirmation demandee : AutoUI accepte
    (tmp_path / "calc.py").write_text(
        "def add(a, b):\n    return a - b  # bug\n", encoding="utf-8"
    )
    agent = Agent(config=cfg, root=tmp_path, ui=AutoUI(), api_key="sk-test")
    agent._client = None  # force la creation via base_url du serveur faux
    # remplacer la construction du client pour pointer sur le faux serveur
    from zagent.providers.client import ChatClient

    agent._client = ChatClient(base_url=base_url, api_key="sk-test", model="glm-4.7")
    yield agent, tmp_path
    server.shutdown()
    server.server_close()


def test_bout_en_bout(fake):
    agent, tmp_path = fake

    events = list(agent.run_turn("corrige la fonction add dans calc.py"))

    # evenements observes
    tool_starts = [e for e in events if e["event"] == "tool_start"]
    tool_dones = [e for e in events if e["event"] == "tool_done"]
    deltas = [e for e in events if e["event"] == "delta"]
    turn_end = [e for e in events if e["event"] == "turn_end"]

    assert [t["name"] for t in tool_starts] == ["read_file", "write_file"]
    assert len(tool_dones) == 2
    assert all(t["ok"] for t in tool_dones)
    assert len(deltas) == 2  # deux fragments de la reponse finale
    assert turn_end and turn_end[0]["stats"].tools == 2

    # fichier reellement corrige
    contenu = (tmp_path / "calc.py").read_text(encoding="utf-8")
    assert "return a + b" in contenu
    assert "a - b" not in contenu

    # la confirmation avec diff a bien ete demandee
    assert len(agent.ui.propositions) == 1
    prop = agent.ui.propositions[0]
    assert prop.kind == "edit"
    assert "a - b" in (prop.old_content or "")
    assert "a + b" in (prop.new_content or "")

    # historique conforme pour reprise
    roles = [m["role"] for m in agent.session.messages]
    assert roles == ["user", "assistant", "tool", "assistant", "tool", "assistant"]
    tool_msgs = [m for m in agent.session.messages if m["role"] == "tool"]
    assert tool_msgs[0]["tool_call_id"] == "call_1"
    assert "lignes" in tool_msgs[0]["content"] or "def add" in tool_msgs[0]["content"]

    # reponse finale cumulee
    final = "".join(d["text"] for d in deltas)
    assert "corrige" in final


def test_persistance_session(fake, tmp_path):
    agent, _ = fake
    list(agent.run_turn("corrige add"))
    path = agent.save_session()
    assert path is not None and path.exists()

    import json

    data = json.loads(path.read_text(encoding="utf-8"))
    assert data["provider"] == "zai"
    assert data["model"] == "glm-4.7"
    assert len(data["messages"]) == 6
