"""Base des outils : registre, schemas JSON, execution et confirmation.

Chaque outil expose :
  - name        : nom vu du modele
  - schema      : schema JSON envoye au fournisseur (function calling)
  - category    : "read" | "write" | "shell" (module la politique de securite)
  - run()       : execution effective

Les outils d'ecriture produisent une Proposition (ancien/nouveau) ; c'est
l'interface qui decide d'appliquer ou non apres confirmation utilisateur.
"""

from __future__ import annotations

import difflib
import json
from dataclasses import dataclass
from pathlib import Path
from typing import Any, Callable

from ..core.security import SecurityPolicy
from ..core.types import ToolCall, ToolResult

MAX_FILE_BYTES = 2 * 1024 * 1024  # 2 Mo : au-dela, lecture refusee
MAX_OUTPUT_CHARS = 8000          # troncature des resultats renvoyes au modele
MAX_SEARCH_HITS = 50


@dataclass
class Proposition:
    """Ecriture proposee par l'agent, en attente de confirmation."""

    path: Path
    new_content: str | None      # None = suppression
    old_content: str | None
    kind: str                    # "create" | "edit" | "delete"
    summary: str = ""


class Tool:
    """Definition d'un outil expose au modele."""

    name: str = ""
    category: str = "read"
    description: str = ""

    @property
    def schema(self) -> dict[str, Any]:
        raise NotImplementedError

    def run(self, call: ToolCall, ctx: "ToolContext") -> str:
        raise NotImplementedError


@dataclass
class ToolContext:
    """Contexte partage entre l'agent, les outils et l'interface."""

    policy: SecurityPolicy
    root: Path
    todos: list[dict[str, Any]]
    propositions: list[Proposition]
    confirm_handler: Callable[[Proposition], bool] | None = None

    def ask_confirmation(self, prop: Proposition) -> bool:
        """Demande la confirmation via le handler installe par l'UI."""
        if self.confirm_handler is None:
            return False  # sans interface : on n'ecrit jamais
        return self.confirm_handler(prop)


class Toolbox:
    """Registre des outils disponibles pour la session."""

    def __init__(self, ctx: ToolContext) -> None:
        self.ctx = ctx
        self._tools: dict[str, Tool] = {}
        self._executed: list[dict[str, Any]] = []

    def register(self, tool: Tool) -> None:
        self._tools[tool.name] = tool

    def names(self) -> list[str]:
        return list(self._tools)

    def schemas(self) -> list[dict[str, Any]]:
        return [t.schema for t in self._tools.values()]

    def executed(self) -> list[dict[str, Any]]:
        """Journal des executions (nom, statut, duree)."""
        return list(self._executed)

    def execute(self, call: ToolCall) -> ToolResult:
        """Execute un appel d'outil et journalise le resultat."""
        import time

        tool = self._tools.get(call.name)
        if tool is None:
            return ToolResult(call.id, f"outil inconnu : {call.name}", ok=False)

        start = time.perf_counter()
        try:
            content = tool.run(call, self.ctx)
            duration = round((time.perf_counter() - start) * 1000)
            self._executed.append(
                {"name": call.name, "status": "ok", "ms": duration}
            )
            return ToolResult(call.id, truncate(content), ok=True)
        except Exception as exc:  # erreur metier : remonte au modele
            duration = round((time.perf_counter() - start) * 1000)
            self._executed.append(
                {"name": call.name, "status": "error", "ms": duration, "error": str(exc)}
            )
            return ToolResult(call.id, f"erreur : {exc}", ok=False)


def truncate(text: str, limit: int = MAX_OUTPUT_CHARS) -> str:
    """Tronque la sortie renvoyee au modele pour proteger le contexte."""
    if len(text) <= limit:
        return text
    cut = text[:limit]
    # remonte au dernier saut de ligne complet pour rester lisible
    nl = cut.rfind("\n")
    if nl > limit // 2:
        cut = cut[:nl]
    return cut + f"\n... [sortie tronquee, {len(text) - len(cut)} caracteres omis]"


def unified_diff(old: str, new: str, path: str) -> str:
    """Diff unifie lisible, utilise pour la confirmation et l'outil diff."""
    diff = difflib.unified_diff(
        old.splitlines(keepends=True),
        new.splitlines(keepends=True),
        fromfile=f"a/{path}",
        tofile=f"b/{path}",
    )
    return "".join(diff)


def _read_text(path: Path) -> str:
    """Lecture robuste : utf-8 puis fallback latin-1."""
    try:
        return path.read_text(encoding="utf-8")
    except UnicodeDecodeError:
        return path.read_text(encoding="latin-1")


def _write_text(path: Path, content: str) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(content, encoding="utf-8", newline="\n")


def _json_args(call: ToolCall, *required: str) -> dict[str, Any]:
    """Valide la presence des cles requises dans les arguments."""
    missing = [k for k in required if k not in call.arguments]
    if missing:
        raise ValueError(f"arguments manquants : {', '.join(missing)}")
    return call.arguments


# ---------------------------------------------------------------- outils --

class ReadFileTool(Tool):
    name = "read_file"
    category = "read"
    description = (
        "Lit un fichier texte du projet et renvoie son contenu. "
        "Utilise cet outil avant de modifier un fichier."
    )

    @property
    def schema(self) -> dict[str, Any]:
        return {
            "type": "function",
            "function": {
                "name": self.name,
                "description": self.description,
                "parameters": {
                    "type": "object",
                    "properties": {
                        "path": {
                            "type": "string",
                            "description": "chemin relatif a la racine du projet",
                        },
                        "offset": {
                            "type": "integer",
                            "description": "ligne de debut (1-based), optionnel",
                        },
                        "limit": {
                            "type": "integer",
                            "description": "nombre de lignes a lire, optionnel",
                        },
                    },
                    "required": ["path"],
                },
            },
        }

    def run(self, call: ToolCall, ctx: ToolContext) -> str:
        args = _json_args(call, "path")
        path = ctx.policy.resolve_read(str(args["path"]))
        if not path.exists():
            return f"fichier introuvable : {args['path']}"
        if path.stat().st_size > MAX_FILE_BYTES:
            return f"fichier trop volumineux ({path.stat().st_size} octets)"
        if path.is_dir():
            return f"{args['path']} est un repertoire, pas un fichier"
        text = _read_text(path)
        lines = text.splitlines()
        offset = max(1, int(args.get("offset", 1)))
        limit = int(args.get("limit", 0)) or len(lines)
        selected = lines[offset - 1 : offset - 1 + limit]
        numbered = "\n".join(
            f"{offset + i:4d} | {line}" for i, line in enumerate(selected)
        )
        header = f"fichier : {args['path']} ({len(lines)} lignes)"
        return header + "\n" + numbered


class WriteFileTool(Tool):
    name = "write_file"
    category = "write"
    description = (
        " cree ou remplace un fichier avec le contenu integral fourni. "
        "Une confirmation avec diff est demandee avant l'application."
    )

    @property
    def schema(self) -> dict[str, Any]:
        return {
            "type": "function",
            "function": {
                "name": self.name,
                "description": self.description,
                "parameters": {
                    "type": "object",
                    "properties": {
                        "path": {"type": "string"},
                        "content": {"type": "string"},
                    },
                    "required": ["path", "content"],
                },
            },
        }

    def run(self, call: ToolCall, ctx: ToolContext) -> str:
        args = _json_args(call, "path", "content")
        path = ctx.policy.resolve_write(str(args["path"]))
        old = _read_text(path) if path.exists() else ""
        kind = "edit" if path.exists() else "create"
        prop = Proposition(
            path=path,
            new_content=str(args["content"]),
            old_content=old,
            kind=kind,
            summary=f"ecriture de {args['path']}",
        )
        if ctx.policy.requires_confirmation("write"):
            if not ctx.ask_confirmation(prop):
                return "ecriture annulee par l'utilisateur"
        _write_text(path, prop.new_content or "")
        return f"fichier {kind == 'create' and 'cree' or 'mis a jour'} : {args['path']} ({len((prop.new_content or '').splitlines())} lignes)"


class EditFileTool(Tool):
    name = "edit_file"
    category = "write"
    description = (
        "Remplace des lignes precises d'un fichier entre old_text et "
        "new_text. Le texte old_text doit exister exactement et une seule fois."
    )

    @property
    def schema(self) -> dict[str, Any]:
        return {
            "type": "function",
            "function": {
                "name": self.name,
                "description": self.description,
                "parameters": {
                    "type": "object",
                    "properties": {
                        "path": {"type": "string"},
                        "old_text": {"type": "string"},
                        "new_text": {"type": "string"},
                    },
                    "required": ["path", "old_text", "new_text"],
                },
            },
        }

    def run(self, call: ToolCall, ctx: ToolContext) -> str:
        args = _json_args(call, "path", "old_text", "new_text")
        path = ctx.policy.resolve_write(str(args["path"]))
        if not path.exists():
            return f"fichier introuvable : {args['path']}"
        text = _read_text(path)
        old_text, new_text = str(args["old_text"]), str(args["new_text"])
        occurrences = text.count(old_text)
        if occurrences == 0:
            return "old_text introuvable dans le fichier"
        if occurrences > 1:
            return f"old_text present {occurrences} fois, edition ambigue"

        new_content = text.replace(old_text, new_text, 1)
        prop = Proposition(
            path=path,
            new_content=new_content,
            old_content=text,
            kind="edit",
            summary=f"edition de {args['path']}",
        )
        if ctx.policy.requires_confirmation("write"):
            if not ctx.ask_confirmation(prop):
                return "edition annulee par l'utilisateur"
        _write_text(path, new_content)
        return f"edition appliquee : {args['path']}"


class ListDirTool(Tool):
    name = "list_dir"
    category = "read"
    description = "Liste le contenu d'un repertoire du projet."

    @property
    def schema(self) -> dict[str, Any]:
        return {
            "type": "function",
            "function": {
                "name": self.name,
                "description": self.description,
                "parameters": {
                    "type": "object",
                    "properties": {
                        "path": {
                            "type": "string",
                            "description": "chemin relatif, racine par defaut",
                        }
                    },
                    "required": [],
                },
            },
        }

    def run(self, call: ToolCall, ctx: ToolContext) -> str:
        raw = str(call.arguments.get("path", "."))
        path = ctx.policy.resolve_read(raw)
        if not path.exists():
            return f"repertoire introuvable : {raw}"
        if not path.is_dir():
            return f"{raw} n'est pas un repertoire"
        entries = sorted(path.iterdir(), key=lambda p: (p.is_file(), p.name.lower()))
        lines = []
        for e in entries[:200]:
            size = e.stat().st_size if e.is_file() else ""
            kind = "D" if e.is_dir() else "F"
            lines.append(f"{kind} {e.name}" + (f" ({size} o)" if size else ""))
        return "\n".join(lines) or "(repertoire vide)"


class SearchInFilesTool(Tool):
    name = "search_in_files"
    category = "read"
    description = (
        "Recherche une sous-chaine dans les fichiers texte du projet "
        "(insensible a la casse) et renvoie fichier:ligne pour chaque concordance."
    )

    @property
    def schema(self) -> dict[str, Any]:
        return {
            "type": "function",
            "function": {
                "name": self.name,
                "description": self.description,
                "parameters": {
                    "type": "object",
                    "properties": {
                        "query": {"type": "string"},
                        "glob": {
                            "type": "string",
                            "description": "filtre de noms, ex *.py",
                        },
                    },
                    "required": ["query"],
                },
            },
        }

    def run(self, call: ToolCall, ctx: ToolContext) -> str:
        args = _json_args(call, "query")
        query = str(args["query"]).lower()
        glob = str(args.get("glob", "*"))
        hits: list[str] = []
        for path in ctx.root.glob("**/" + glob):
            rel = path.relative_to(ctx.root)
            if path.is_dir():
                continue
            try:
                if path.stat().st_size > MAX_FILE_BYTES:
                    continue
                text = _read_text(path)
            except OSError:
                continue
            for i, line in enumerate(text.splitlines(), start=1):
                if query in line.lower():
                    hits.append(f"{rel.as_posix()}:{i}: {line.strip()[:160]}")
                    if len(hits) >= MAX_SEARCH_HITS:
                        return "\n".join(hits) + "\n... (limite de 50 concordances atteinte)"
        return "\n".join(hits) or f"aucune concordance pour : {args['query']}"


class RunCommandTool(Tool):
    name = "run_command"
    category = "shell"
    description = (
        "Execute une commande shell dans le repertoire du projet et renvoie "
        "la sortie. Reserve aux taches utiles : tests, builds, git. "
        "Toute commande sensible est refusee."
    )

    @property
    def schema(self) -> dict[str, Any]:
        return {
            "type": "function",
            "function": {
                "name": self.name,
                "description": self.description,
                "parameters": {
                    "type": "object",
                    "properties": {
                        "command": {"type": "string"},
                        "timeout": {
                            "type": "integer",
                            "description": "delai en secondes, 60 par defaut",
                        },
                    },
                    "required": ["command"],
                },
            },
        }

    def run(self, call: ToolCall, ctx: ToolContext) -> str:
        import subprocess

        args = _json_args(call, "command")
        command = str(args["command"])
        ctx.policy.check_command(command)
        if ctx.policy.requires_confirmation("shell"):
            fake = Proposition(
                path=ctx.root, new_content=None, old_content=None,
                kind="command", summary=command,
            )
            if not ctx.ask_confirmation(fake):
                return "commande annulee par l'utilisateur"
        timeout = min(300, int(args.get("timeout", 60)))
        try:
            proc = subprocess.run(
                command,
                shell=True,
                cwd=str(ctx.root),
                capture_output=True,
                text=True,
                timeout=timeout,
            )
        except subprocess.TimeoutExpired:
            return f"commande interrompue apres {timeout} s"
        out = (proc.stdout or "") + (proc.stderr or "")
        status = f"code de retour : {proc.returncode}"
        return out.strip() + "\n" + status


class UpdateTodosTool(Tool):
    name = "update_todos"
    category = "read"
    description = (
        "Met a jour la liste de taches visible par l'utilisateur. Remplace "
        "la liste entiere a chaque appel."
    )

    @property
    def schema(self) -> dict[str, Any]:
        return {
            "type": "function",
            "function": {
                "name": self.name,
                "description": self.description,
                "parameters": {
                    "type": "object",
                    "properties": {
                        "todos": {
                            "type": "array",
                            "items": {
                                "type": "object",
                                "properties": {
                                    "text": {"type": "string"},
                                    "done": {"type": "boolean"},
                                    "active": {"type": "boolean"},
                                },
                                "required": ["text"],
                            },
                        }
                    },
                    "required": ["todos"],
                },
            },
        }

    def run(self, call: ToolCall, ctx: ToolContext) -> str:
        args = _json_args(call, "todos")
        todos = args["todos"]
        if not isinstance(todos, list):
            return "todos doit etre une liste"
        ctx.todos = [
            {
                "text": str(t.get("text", "")),
                "done": bool(t.get("done", False)),
                "active": bool(t.get("active", False)),
            }
            for t in todos
        ]
        return f"{len(ctx.todos)} taches enregistrees"


DEFAULT_TOOLS: list[type[Tool]] = [
    ReadFileTool,
    WriteFileTool,
    EditFileTool,
    ListDirTool,
    SearchInFilesTool,
    RunCommandTool,
    UpdateTodosTool,
]


def build_toolbox(ctx: ToolContext) -> Toolbox:
    """Instancie la boite a outils standard avec son contexte."""
    box = Toolbox(ctx)
    for cls in DEFAULT_TOOLS:
        box.register(cls())
    return box
