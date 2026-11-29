"""Garde-fous de securite : chemins, commandes, confirmations.

Toute action sensible passe par SecurityPolicy qui decide si elle est
autorisable, interdite, ou soumise a confirmation explicite de l'utilisateur.
"""

from __future__ import annotations

import os
import re
import shutil
from pathlib import Path

from .types import SecurityError

# Repertoires a ne jamais modifier ni traverser.
FORBIDDEN_DIR_NAMES = {
    "node_modules", ".git", "__pycache__", ".venv", "venv",
    "windows", "system32", "sysvol",
}

# Binaires systeme sensibles sous Windows : jamais executes via l'agent.
FORBIDDEN_COMMANDS = {
    "format", "diskpart", "reg", "regedit", "bcdedit", "vssadmin",
    "shutdown", "taskkill", "netsh", "cipher", "takeown", "icacls",
    "del", "rd", "rmdir", "erase", "mklink", "del /f",
}

# Depots distants interdits (fuite de donnees ou intrusion).
FORBENDED_HOSTS = []


def _resolve(root: Path, target: str) -> Path:
    """Resout un chemin cible et verifie qu'il reste dans la racine autorisee."""
    root_abs = root.resolve()
    p = Path(target)
    if not p.is_absolute():
        p = root / p
    resolved = p.resolve()
    if os.name == "nt":
        # insensible a la casse sous Windows : comparaison en minuscules
        inside = str(resolved).lower().startswith(str(root_abs).lower())
    else:
        inside = str(resolved).startswith(str(root_abs))
    if not inside:
        raise SecurityError(
            f"chemin hors de la racine autorisee : {target} (racine = {root_abs})"
        )
    return resolved


class SecurityPolicy:
    """Politique de securite appliquee a chaque appel d'outil.

    modes possibles pour chaque categorie d'action :
      - "auto"     : autorise sans confirmation
      - "confirm"  : demande une confirmation interactive avec diff
      - "deny"     : refuse systematiquement
    """

    def __init__(
        self,
        root: Path,
        read_mode: str = "auto",
        write_mode: str = "confirm",
        shell_mode: str = "confirm",
        forbidden_dirs: set[str] | None = None,
        forbidden_commands: set[str] | None = None,
    ) -> None:
        self.root = Path(root).resolve()
        self.modes = {
            "read": read_mode,
            "write": write_mode,
            "shell": shell_mode,
        }
        self.forbidden_dirs = forbidden_dirs or FORBIDDEN_DIR_NAMES
        self.forbidden_commands = forbidden_commands or FORBIDDEN_COMMANDS

    # ---- chemins ----

    def resolve_read(self, target: str) -> Path:
        """Chemin autorise en lecture, ou SecurityError."""
        resolved = _resolve(self.root, target)
        if self._touches_forbidden_dir(resolved):
            raise SecurityError(
                f"lecture refusee : {resolved} traverse un repertoire protege"
            )
        return resolved

    def resolve_write(self, target: str) -> Path:
        """Chemin autorise en ecriture, ou SecurityError."""
        resolved = _resolve(self.root, target)
        if self._touches_forbidden_dir(resolved):
            raise SecurityError(
                f"ecriture refusee : {resolved} traverse un repertoire protege"
            )
        return resolved

    def _touches_forbidden_dir(self, resolved: Path) -> bool:
        parts = {p.lower() for p in resolved.parts}
        return bool(parts & {d.lower() for d in self.forbidden_dirs})

    # ---- confirmations ----

    def requires_confirmation(self, category: str) -> bool:
        """True si la categorie d'action exige une confirmation utilisateur."""
        return self.modes.get(category, "confirm") == "confirm"

    def set_mode(self, category: str, mode: str) -> None:
        if mode not in ("auto", "confirm", "deny"):
            raise ValueError(f"mode inconnu : {mode}")
        if category not in ("read", "write", "shell"):
            raise ValueError(f"categorie inconnue : {category}")
        self.modes[category] = mode

    # ---- commandes shell ----

    def check_command(self, command: str) -> None:
        """Valide une commande shell avant execution, ou SecurityError."""
        stripped = command.strip()
        if not stripped:
            raise SecurityError("commande vide")
        # nom du binaire appele (premier mot, sans chemin)
        head = re.split(r"\s+", stripped, maxsplit=1)[0]
        binary = Path(head).name.lower().rstrip(".exe")
        if binary in self.forbidden_commands:
            raise SecurityError(f"commande interdite : {head}")
        if binary in ("powershell", "pwsh", "cmd"):
            # autorise en tant que lanceur seulement si la sous-commande est propre
            if " -encodedcommand" in stripped.lower():
                raise SecurityError("powershell -encodedcommand interdit")
        if re.search(r"(?i)\bremove-item\b|\brm\s+-rf\s+/", stripped):
            raise SecurityError("suppression recursive de racine interdite")
