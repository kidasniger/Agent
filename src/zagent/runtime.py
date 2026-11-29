"""Boucles d'execution : question unique et session interactive REPL.

Le runtime consomme les evenements produits par Agent.run_turn et les
traduit en rendu console via le module ui.
"""

from __future__ import annotations

import sys
from typing import Any

from .ui import (
    banner,
    dim,
    error,
    goodbye,
    info,
    message_agent_markdown,
    message_user,
    stats_line,
    tool_event,
    todos_view,
    interrupted,
)

HELP_TEXT = """commandes locales :
  /taches      affiche la liste de taches en cours
  /stats       statistiques de la session
  /modele ID   change de modele en cours de session
  /aide        cette aide
  /quitter     termine la session (Ctrl+C et Ctrl+D fonctionnent aussi)"""


def consume_events(agent: Any, events: Any, ui: Any) -> dict[str, Any]:
    """Consomme les evenements d'un tour et rend le rendu console."""
    stats = None
    for ev in events:
        kind = ev["event"]
        if kind == "delta":
            ui.console_print_raw(ev["text"])
        elif kind == "tool_start":
            tool_event(ev["name"], "...")
        elif kind == "tool_done":
            tool_event(ev["name"], "ok" if ev["ok"] else "err", ev.get("detail", ""))
            todos_view(agent.ctx.todos)
        elif kind == "usage":
            pass
        elif kind == "error":
            error(ev["message"])
        elif kind == "turn_end":
            stats = ev["stats"]
    if stats is None:
        stats = type("S", (), {"hops": 0, "tools": 0, "tokens_in": 0, "tokens_out": 0, "errors": []})()
    return {"stats": stats}


def run_agent_once(agent: Any, question: str) -> int:
    """Mode ask : une question, reponse affichee, sortie."""
    banner()
    message_user(question)
    events = agent.run_turn(question)
    _render_stream(agent, events)
    agent.save_session()
    return 0


def run_interactive(agent: Any) -> int:
    """Mode principal : REPL multi-tours."""
    banner()
    info(f"projet : {agent.root}")
    info(f"fournisseur : {agent.config.provider} | modele : {agent.session.model}")
    if agent.config.write_mode == "confirm":
        dim("mode securise : chaque ecriture demande une confirmation avec diff")
    dim("tapez /aide pour les commandes locales")

    while True:
        try:
            console_input = input("\n> ")
        except (KeyboardInterrupt, EOFError):
            interrupted()
            break
        line = console_input.strip()
        if not line:
            continue

        if line.startswith("/"):
            if _local_command(agent, line):
                continue
            break

        message_user(line)
        events = agent.run_turn(line)
        _render_stream(agent, events)
        agent.save_session()

    goodbye()
    agent.save_session()
    return 0


def _render_stream(agent: Any, events: Any) -> None:
    """Affiche le flux d'un tour : deltas en direct puis markdown final."""
    from .ui import console

    final_parts: list[str] = []
    for ev in events:
        kind = ev["event"]
        if kind == "delta":
            final_parts.append(ev["text"])
        elif kind == "tool_start":
            tool_event(ev["name"], "...")
        elif kind == "tool_done":
            tool_event(ev["name"], "ok" if ev["ok"] else "err", ev.get("detail", ""))
            todos_view(agent.ctx.todos)
        elif kind == "error":
            error(ev["message"])
        elif kind == "turn_end":
            st = ev["stats"]
            stats_line(st.hops, st.tokens_in + st.tokens_out, st.tools)
    if final_parts:
        message_agent_markdown("".join(final_parts))


def _local_command(agent: Any, line: str) -> bool:
    """Traite une commande locale /xxx. Retourne False pour quitter."""
    parts = line.split(maxsplit=1)
    cmd = parts[0].lower()
    arg = parts[1] if len(parts) > 1 else ""

    if cmd in ("/quitter", "/quit", "/exit"):
        return False

    if cmd in ("/aide", "/help", "/?"):
        info(HELP_TEXT)
    elif cmd in ("/taches", "/todos"):
        todos_view(agent.ctx.todos)
    elif cmd in ("/stats",):
        from .core.config import PROVIDERS

        info(f"modele : {agent.session.model} | fournisseur : {agent.config.provider}")
        executed = agent.toolbox.executed()
        for e in executed[-10:]:
            tool_event(e["name"], e["status"], f"{e['ms']} ms")
    elif cmd in ("/modele", "/model"):
        if arg:
            agent.switch_model(arg)
            info(f"modele change : {arg}")
        else:
            from rich.table import Table

            from .ui import console

            models = agent.config.model_list(agent.config.provider)
            table = Table(title="modeles disponibles")
            table.add_column("id", style="cyan")
            table.add_column("label")
            for m in models:
                marker = " (courant)" if m["id"] == agent.session.model else ""
                table.add_row(m["id"], m["label"] + marker)
            console.print(table)
    else:
        error(f"commande locale inconnue : {parts[0]} (tapez /aide)")
    return True
