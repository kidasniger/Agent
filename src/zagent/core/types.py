"""Briques communes : exceptions et modeles de donnees."""

from __future__ import annotations

from dataclasses import dataclass, field
from typing import Any


class ZAgentError(Exception):
    """Erreur de base du logiciel."""


class SecurityError(ZAgentError):
    """Violation d'une regle de securite (chemin hors racine, commande interdite...)."""


class ProviderError(ZAgentError):
    """Erreur remonte par un fournisseur d'IA (HTTP, authentification, quota...)."""


class CancelledError(ZAgentError):
    """Action annulee par l'utilisateur."""


@dataclass
class ToolCall:
    """Un appel d'outil demande par le modele."""

    id: str
    name: str
    arguments: dict[str, Any] = field(default_factory=dict)

    @classmethod
    def from_api(cls, payload: dict[str, Any]) -> "ToolCall":
        """Construit un ToolCall depuis le format d'API OpenAI-compatible."""
        import json

        raw = payload.get("function", {}).get("arguments", "{}")
        if isinstance(raw, str):
            try:
                args = json.loads(raw) if raw.strip() else {}
            except json.JSONDecodeError:
                args = {"_raw": raw}
        else:
            args = raw or {}
        return cls(
            id=payload.get("id", ""),
            name=payload.get("function", {}).get("name", ""),
            arguments=args,
        )


@dataclass
class ToolResult:
    """Resultat d'execution d'un outil, renvoye au modele."""

    call_id: str
    content: str
    ok: bool = True

    def to_api(self) -> dict[str, Any]:
        """Format message role=tool attendu par les API OpenAI-compatibles."""
        return {
            "role": "tool",
            "tool_call_id": self.call_id,
            "content": self.content,
        }
