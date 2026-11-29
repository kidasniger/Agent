"""Sessions : historique persiste, reprise de conversation, gestion du contexte.

Une session est un fichier JSON horodate dans config_dir()/sessions/.
Les messages suivent le format API (role/content/tool_calls) pour pouvoir
etre renvoyes tels quels au fournisseur lors d'une reprise.
"""

from __future__ import annotations

import json
import time
import uuid
from dataclasses import dataclass, field
from pathlib import Path
from typing import Any

from .config import config_dir

MAX_CONTEXT_MESSAGES = 80  # au-dela, les plus anciens sont compactes


@dataclass
class Session:
    """Historique complet d'une conversation avec l'agent."""

    id: str = field(default_factory=lambda: uuid.uuid4().hex[:12])
    created: float = field(default_factory=time.time)
    messages: list[dict[str, Any]] = field(default_factory=list)
    provider: str = ""
    model: str = ""
    root: str = ""
    title: str = ""

    # ---- acces ----

    def append(self, message: dict[str, Any]) -> None:
        self.messages.append(message)

    def as_api(self) -> list[dict[str, Any]]:
        """Messages prets a etre renvoyes au fournisseur."""
        return [m for m in self.messages if m.get("role") != "summary"]

    def last_user_message(self) -> str:
        for m in reversed(self.messages):
            if m.get("role") == "user" and isinstance(m.get("content"), str):
                return m["content"]
        return ""

    def token_estimate(self) -> int:
        """Estimation grossiere : 1 token pour 4 caracteres."""
        total = 0
        for m in self.messages:
            content = m.get("content")
            if isinstance(content, str):
                total += len(content) // 4
            elif content is None and m.get("tool_calls"):
                total += 64
        return total

    # ---- contexte ----

    def compact_context(self, keep_recent: int = 20) -> dict[str, Any] | None:
        """Remplace les messages anciens par un resume compact.

        Retourne le message resume insere, ou None si rien a compacter.
        Invoque quand l'historique depasse MAX_CONTEXT_MESSAGES.
        """
        if len(self.messages) <= MAX_CONTEXT_MESSAGES:
            return None
        old = self.messages[:-keep_recent]
        recent = self.messages[-keep_recent:]
        summary = self._build_summary(old)
        self.messages = [{"role": "summary", "content": summary}] + recent
        return self.messages[0]

    @staticmethod
    def _build_summary(old_messages: list[dict[str, Any]]) -> str:
        """Resume des echanges anciens : qui a parle, quels outils, quelle issue."""
        parts: list[str] = []
        tools: list[str] = []
        user_count = 0
        for m in old_messages:
            role = m.get("role")
            if role == "user":
                user_count += 1
                content = m.get("content")
                if isinstance(content, str) and content:
                    parts.append("utilisateur : " + content[:120])
            elif role == "assistant" and m.get("tool_calls"):
                for tc in m["tool_calls"]:
                    fn = tc.get("function", {})
                    if fn.get("name"):
                        tools.append(fn["name"])
            elif role == "tool":
                content = m.get("content", "")
                if isinstance(content, str) and "erreur" in content.lower():
                    parts.append("outil en erreur : " + content[:100])
        lines = ["[resume de contexte compacte]"]
        if user_count:
            lines.append(f"{user_count} messages utilisateur anterieurs.")
        if parts:
            lines.append("points cles :")
            lines.extend("  - " + p for p in parts[:8])
        if tools:
            from collections import Counter

            counted = Counter(tools)
            lines.append(
                "outils utilises : "
                + ", ".join(f"{k} ({v})" for k, v in counted.most_common())
            )
        return "\n".join(lines)

    # ---- persistance ----

    def to_dict(self) -> dict[str, Any]:
        return {
            "id": self.id,
            "created": self.created,
            "title": self.title,
            "provider": self.provider,
            "model": self.model,
            "root": self.root,
            "messages": self.messages,
        }

    @classmethod
    def from_dict(cls, data: dict[str, Any]) -> "Session":
        return cls(
            id=data.get("id", uuid.uuid4().hex[:12]),
            created=float(data.get("created", time.time())),
            messages=list(data.get("messages", [])),
            provider=data.get("provider", ""),
            model=data.get("model", ""),
            root=data.get("root", ""),
            title=data.get("title", ""),
        )

    def save(self, directory: Path | None = None) -> Path:
        """Persiste la session sur disque."""
        base = directory or (config_dir() / "sessions")
        base.mkdir(parents=True, exist_ok=True)
        path = base / f"{self.id}.json"
        path.write_text(
            json.dumps(self.to_dict(), indent=1, ensure_ascii=False),
            encoding="utf-8",
        )
        return path


def list_sessions(directory: Path | None = None) -> list[dict[str, Any]]:
    """Metadonnees des sessions disponibles, de la plus recente a la plus ancienne."""
    base = directory or (config_dir() / "sessions")
    if not base.exists():
        return []
    items = []
    for path in base.glob("*.json"):
        try:
            data = json.loads(path.read_text(encoding="utf-8"))
        except (json.JSONDecodeError, OSError):
            continue
        items.append(
            {
                "id": data.get("id", path.stem),
                "title": data.get("title", ""),
                "created": float(data.get("created", 0)),
                "provider": data.get("provider", ""),
                "model": data.get("model", ""),
                "messages": len(data.get("messages", [])),
                "path": str(path),
            }
        )
    items.sort(key=lambda m: m["created"], reverse=True)
    return items


def load_session(session_id: str, directory: Path | None = None) -> Session | None:
    """Charge une session par identifiant, ou None si introuvable."""
    base = directory or (config_dir() / "sessions")
    path = base / f"{session_id}.json"
    if not path.exists():
        return None
    try:
        data = json.loads(path.read_text(encoding="utf-8"))
    except (json.JSONDecodeError, OSError):
        return None
    return Session.from_dict(data)
