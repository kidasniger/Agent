"""Adaptateur UI : ce que l'agent appelle, sans dependance directe a rich.

L'agent attend un objet ui avec :
  - console_print_raw(text)         : flux de tokens
  - confirm_proposition(prop, root) : confirmation d'ecriture
"""

from __future__ import annotations

from pathlib import Path
from typing import Any

from .ui import console, confirm_proposition


class UIHooks:
    """Pont entre l'agent et le rendu rich."""

    def console_print_raw(self, text: str) -> None:
        console.print(text, end="", highlight=False)

    def confirm_proposition(self, prop: Any, root: Path) -> bool:
        return confirm_proposition(prop, root)
