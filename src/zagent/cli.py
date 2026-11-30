"""Point d'entree en ligne de commande : zagent.

Sous-commandes :
  (aucune)   demarre une session interactive dans le dossier courant
  ask "..."  une question unique, reponse affichee, pas d'interaction
  sessions   liste les sessions enregistrees
  resume ID  reprend une session
  config     lit/ecrit la configuration (modele, fournisseur, modes)
  key        enregistre une cle API dans le fichier de configuration local
  version    affiche la version
"""

from __future__ import annotations

import argparse
import getpass
import sys
from pathlib import Path

from . import __version__
from .core.config import PROVIDERS, Config, load_config, save_config
from .core.session import list_sessions, load_session
from .core.types import ZAgentError
from .ui import (
    banner,
    console,
    dim,
    error,
    goodbye,
    info,
    message_agent_markdown,
    message_user,
    session_list_view,
    stats_line,
    tool_event,
    todos_view,
    interrupted,
)

EXIT_OK = 0
EXIT_ERROR = 1
EXIT_INTERRUPT = 130


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        prog="zagent",
        description="agent de code en ligne de commande propulse par GLM",
    )
    parser.add_argument("--model", help="surcharge le modele pour cette execution")
    parser.add_argument("--provider", choices=PROVIDERS.keys(), help="fournisseur pour cette execution")
    parser.add_argument("--root", type=Path, help="repertoire racine du projet (defaut : courant)")
    parser.add_argument("--auto", action="store_true", help="auto-accept des ecritures et commandes")
    parser.add_argument("--session-id", help="reprend la session donnee")
    parser.add_argument("--version", action="store_true", help=argparse.SUPPRESS)
    sub = parser.add_subparsers(dest="command")

    p_sessions = sub.add_parser("sessions", help="lister les sessions enregistrees")
    p_sessions.add_argument("--dir", type=Path, help="repertoire de sessions perso")

    p_resume = sub.add_parser("resume", help="reprendre une session")
    p_resume.add_argument("session_id")

    p_conf = sub.add_parser("config", help="lire ou modifier la configuration")
    p_conf.add_argument("--set", nargs=2, metavar=("CLE", "VALEUR"), action="append")
    p_conf.add_argument("--show", action="store_true")

    p_key = sub.add_parser("key", help="enregistrer une cle API")
    p_key.add_argument("--provider", choices=PROVIDERS.keys(), default="zai")
    p_key.add_argument("--stdin", action="store_true", help="lire la cle sur l'entree standard")

    sub.add_parser("version", help="afficher la version")
    return parser


# ------------------------------------------------------------------ entree --

def main(argv: list[str] | None = None) -> int:
    parser = build_parser()

    # pre-tri a la main : le premier mot non-option est soit une sous-commande,
    # soit le debut d'une question libre (mode ask)
    raw = list(sys.argv[1:] if argv is None else argv)
    subcommands = ("sessions", "resume", "config", "key", "version")
    first = next((a for a in raw if not a.startswith("-")), None)
    ask_words: list[str] = []
    if first is not None and first not in subcommands:
        # question libre : on isole les mots non-options pour "ask"
        rest = []
        for a in raw:
            if not a.startswith("-"):
                ask_words.append(a)
            else:
                rest.append(a)
        raw = rest

    args = parser.parse_args(raw)
    args.ask = ask_words

    try:
        if args.version:
            print(f"zagent {__version__}")
            return EXIT_OK

        if args.command == "version":
            print(f"zagent {__version__}")
            return EXIT_OK

        if args.command == "sessions":
            return cmd_sessions(args)

        if args.command == "resume":
            return cmd_resume(args)

        if args.command == "config":
            return cmd_config(args)

        if args.command == "key":
            return cmd_key(args)

        # mode ask : une question unique
        if args.ask:
            return cmd_ask(args)

        return cmd_interactive(args)

    except KeyboardInterrupt:
        interrupted()
        return EXIT_INTERRUPT
    except ZAgentError as exc:
        error(str(exc))
        return EXIT_ERROR


# -------------------------------------------------------------- sous-commandes --

def cmd_sessions(args: argparse.Namespace) -> int:
    sessions = list_sessions(getattr(args, "dir", None))
    session_list_view(sessions)
    return EXIT_OK


def cmd_resume(args: argparse.Namespace) -> int:
    session = load_session(args.session_id)
    if session is None:
        error(f"session introuvable : {args.session_id}")
        return EXIT_ERROR
    info(f"reprise de la session {session.id} ({session.title or 'sans titre'})")
    ns = argparse.Namespace(
        ask=[], model=session.model, provider=session.provider,
        root=Path(session.root) if session.root else Path.cwd(),
        auto=False, session_id=session.id, version=False,
    )
    return cmd_interactive(ns, session=session)


def cmd_config(args: argparse.Namespace) -> int:
    cfg = load_config()
    if args.set:
        for key, value in args.set:
            _apply_setting(cfg, key, value)
        save_config(cfg)
        info("configuration mise a jour")
    _print_config(cfg)
    return EXIT_OK


def _apply_setting(cfg: Config, key: str, value: str) -> None:
    mapping = {
        "provider": "provider",
        "model": "model",
        "temperature": "temperature",
        "max_hops": "max_hops",
        "read_mode": "read_mode",
        "write_mode": "write_mode",
        "shell_mode": "shell_mode",
    }
    if key not in mapping:
        raise ZAgentError(f"cle de configuration inconnue : {key}")
    field_name = mapping[key]
    if field_name in ("temperature",):
        cfg.temperature = float(value)
    elif field_name in ("max_hops",):
        cfg.max_hops = int(value)
    else:
        setattr(cfg, field_name, value)


def _print_config(cfg: Config) -> None:
    from rich.table import Table

    table = Table(title="configuration")
    table.add_column("cle", style="cyan")
    table.add_column("valeur")
    table.add_row("provider", cfg.provider)
    table.add_row("model", cfg.model)
    table.add_row("temperature", str(cfg.temperature))
    table.add_row("max_hops", str(cfg.max_hops))
    table.add_row("read_mode", cfg.read_mode)
    table.add_row("write_mode", cfg.write_mode)
    table.add_row("shell_mode", cfg.shell_mode)
    table.add_row("sessions", str(cfg.history_root()))
    console.print(table)


def cmd_key(args: argparse.Namespace) -> int:
    cfg = load_config()
    if args.stdin:
        key = sys.stdin.readline().strip()
    else:
        key = getpass.getpass("cle API (saisie masquee) : ")
    if not key:
        error("cle vide")
        return EXIT_ERROR
    cfg.keys[args.provider] = key
    cfg.provider = args.provider
    save_config(cfg)
    info(f"cle enregistree pour {args.provider} dans le fichier de configuration")
    return EXIT_OK


# ------------------------------------------------------------------ modes --

def cmd_ask(args: argparse.Namespace) -> int:
    question = " ".join(args.ask)
    from .agent import Agent
    from .runtime import run_agent_once

    agent = _make_agent(args)
    return run_agent_once(agent, question)


def cmd_interactive(args: argparse.Namespace, session=None) -> int:
    from .runtime import run_interactive

    agent = _make_agent(args, session=session)
    return run_interactive(agent)


def _make_agent(args: argparse.Namespace, session=None):
    from .agent import Agent

    cfg = load_config()
    if args.provider:
        cfg.provider = args.provider
        default_model = PROVIDERS[args.provider]["default_model"]
        if not args.model or cfg.model not in [m["id"] for m in PROVIDERS[args.provider]["models"]]:
            cfg.model = default_model
    if args.model:
        cfg.model = args.model
    if args.auto:
        cfg.write_mode = "auto"
        cfg.shell_mode = "auto"

    root = (args.root or Path.cwd()).resolve()
    if not root.exists():
        raise ZAgentError(f"repertoire introuvable : {root}")

    from .uihooks import UIHooks

    return Agent(config=cfg, root=root, ui=UIHooks(), session=session)


if __name__ == "__main__":
    sys.exit(main())
