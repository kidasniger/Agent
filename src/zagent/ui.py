"""Interface console basee sur rich : rendu des messages, diffs, confirmations.

Aucune dependance a des caracteres decoratifs : la mise en page repose
sur les couleurs et l'alignement fournis par rich.
"""

from __future__ import annotations

import sys
from pathlib import Path

from rich.console import Console
from rich.markdown import Markdown
from rich.panel import Panel
from rich.prompt import Confirm, Prompt
from rich.syntax import Syntax
from rich.table import Table
from rich.text import Text

from .tools.base import Proposition, unified_diff

console = Console()

LABEL_USER = "vous"
LABEL_AGENT = "zagent"
LABEL_TOOL = "outil"

STYLES = {
    "user": "bold cyan",
    "agent": "bold green",
    "tool": "bold yellow",
    "ok": "green",
    "err": "bold red",
    "dim": "grey62",
    "accent": "bold cyan",
}


def banner() -> None:
    """Banniere de demarrage, sans artifice."""
    console.print()
    console.rule("[bold cyan]ZAgent[/]")
    console.print(
        "agent de code en ligne de commande - GLM via API z.ai",
        style=STYLES["dim"],
        justify="center",
    )
    console.print()


def message_user(text: str) -> None:
    console.print(Text(f"{LABEL_USER} > ", style=STYLES["user"]), end="")
    console.print(text, highlight=False)


def message_agent_stream(chunk: str) -> None:
    """Affiche un fragment de reponse en direct."""
    console.print(chunk, end="", highlight=False)


def message_agent_markdown(text: str) -> None:
    console.print()
    console.print(Markdown(text))


def tool_event(name: str, status: str, detail: str = "") -> None:
    """Ligne journal d'un appel d'outil."""
    icon_ok = "OK"
    icon_err = "!!"
    mark = icon_ok if status == "ok" else icon_err
    line = Text()
    line.append(f"[{name}] ", style=STYLES["tool"])
    line.append(mark + " ", style=STYLES["ok"] if status == "ok" else STYLES["err"])
    if detail:
        line.append(detail, style=STYLES["dim"])
    console.print(line)


def error(text: str) -> None:
    console.print(Panel(Text(text), style=STYLES["err"], title="erreur"))


def info(text: str) -> None:
    console.print(Text(text), style=STYLES["accent"])


def dim(text: str) -> None:
    console.print(Text(text), style=STYLES["dim"])


def todos_view(todos: list[dict[str, object]]) -> None:
    """Rendu de la liste de taches en cours."""
    if not todos:
        return
    table = Table(box=None, show_header=False, pad_edge=False)
    table.add_column(width=3)
    table.add_column(ratio=1)
    for t in todos:
        state = "x" if t.get("done") else ("-" if t.get("active") else " ")
        style = "grey62" if t.get("done") else ("bold" if t.get("active") else "")
        table.add_row(f"[{state}]", Text(str(t.get("text", "")), style=style))
    console.print(Panel(table, title="taches", border_style="grey37"))


def _diff_syntax(diff_text: str) -> Syntax:
    return Syntax(diff_text, "diff", theme="ansi_dark", word_wrap=False)


def confirm_proposition(prop: Proposition, root: Path) -> bool:
    """Affiche la proposition d'ecriture et demande la decision."""
    if prop.kind == "command":
        console.print(
            Panel(
                Text(prop.summary, style="bold yellow"),
                title="commande a confirmer",
                border_style="yellow",
            )
        )
        return Confirm.ask("executer cette commande ?", default=False)

    rel = prop.path
    try:
        rel = prop.path.relative_to(root)
    except ValueError:
        pass

    title = {"create": "creation de fichier", "edit": "modification", "delete": "suppression"}[
        prop.kind
    ]
    if prop.old_content is None and prop.new_content is None:
        diff_text = "(sans changement de contenu)"
    else:
        diff_text = unified_diff(prop.old_content or "", prop.new_content or "", str(rel))
        if not diff_text:
            diff_text = "(aucune difference de contenu)"

    console.print()
    console.print(
        Panel(
            _diff_syntax(diff_text),
            title=f"{title} : {rel}",
            border_style="yellow",
        )
    )
    answer = Prompt.ask(
        "appliquer ce changement",
        choices=["o", "n", "t"],
        default="n",
    )
    if answer == "o":
        return True
    if answer == "t":  # cette fois seulement : mode auto pour le reste du tour
        info("auto-accept active pour ce tour")
        return True
    return False


def session_list_view(sessions: list[dict[str, object]]) -> None:
    """Table des sessions reprendables."""
    table = Table(title="sessions enregistrees")
    table.add_column("id", style="cyan")
    table.add_column("titre")
    table.add_column("messages", justify="right")
    table.add_column("fournisseur")
    table.add_column("modele")
    if not sessions:
        console.print("aucune session enregistree")
        return
    for s in sessions:
        table.add_row(
            str(s.get("id", "")),
            str(s.get("title", "")) or "-",
            str(s.get("messages", 0)),
            str(s.get("provider", "")),
            str(s.get("model", "")),
        )
    console.print(table)


def stats_line(hops: int, tokens: int, tools: int) -> None:
    """Ligne de statistiques de fin de tour."""
    dim(f"hop {hops} | ~{tokens} tokens | {tools} appels d'outils")


def interrupted() -> None:
    console.print()
    dim("operation interrompue")


def goodbye() -> None:
    console.print()
    dim("fin de session")
