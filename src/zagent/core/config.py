"""Configuration : chargement fichier + variables d'environnement.

Le fichier vit dans %APPDATA%/zagent/config.json (ou ~/.config/zagent/
hors Windows). Les secrets ne sont jamais ecrits dans le fichier :
ils viennent des variables d'environnement, du keyring optionnel
ou d'une invite interactive.
"""

from __future__ import annotations

import json
import os
import platform
from dataclasses import dataclass, field, asdict
from pathlib import Path
from typing import Any

from .types import ZAgentError

ENV_KEYS = {
    "zai": "ZAI_API_KEY",
    "openrouter": "OPENROUTER_API_KEY",
    "groq": "GROQ_API_KEY",
    "nvidia": "NVIDIA_API_KEY",
}

PROVIDERS: dict[str, dict[str, Any]] = {
    "zai": {
        "label": "z.ai (GLM)",
        "base_url": "https://api.z.ai/api/paas/v4",
        "default_model": "glm-4.7",
        "models": [
            {"id": "glm-4.7", "label": "GLM-4.7 (equilibre)"},
            {"id": "glm-4.7-flash", "label": "GLM-4.7 Flash (rapide)"},
        ],
    },
    "openrouter": {
        "label": "OpenRouter",
        "base_url": "https://openrouter.ai/api/v1",
        "default_model": "anthropic/claude-sonnet-4",
        "models": [
            {"id": "anthropic/claude-sonnet-4", "label": "Claude Sonnet 4"},
            {"id": "openai/gpt-4o-mini", "label": "GPT-4o mini"},
            {"id": "z-ai/glm-4.6", "label": "GLM-4.6"},
        ],
    },
    "groq": {
        "label": "Groq",
        "base_url": "https://api.groq.com/openai/v1",
        "default_model": "llama-3.3-70b-versatile",
        "models": [
            {"id": "llama-3.3-70b-versatile", "label": "Llama 3.3 70B"},
        ],
    },
    "nvidia": {
        "label": "NVIDIA NIM",
        "base_url": "https://integrate.api.nvidia.com/v1",
        "default_model": "meta/llama-3.3-70b-instruct",
        "models": [
            {"id": "meta/llama-3.3-70b-instruct", "label": "Llama 3.3 70B"},
        ],
    },
}


def config_dir() -> Path:
    """Repertoire de configuration selon l'OS."""
    if platform.system() == "Windows":
        base = os.environ.get("APPDATA", str(Path.home() / "AppData" / "Roaming"))
        return Path(base) / "zagent"
    return Path.home() / ".config" / "zagent"


def config_path() -> Path:
    return config_dir() / "config.json"


@dataclass
class Config:
    """Configuration utilisateur persistee."""

    provider: str = "zai"
    model: str = "glm-4.7"
    temperature: float = 0.3
    max_hops: int = 12
    read_mode: str = "auto"
    write_mode: str = "confirm"
    shell_mode: str = "confirm"
    history_dir: str = ""  # vide = config_dir()/sessions
    keys: dict[str, str] = field(default_factory=dict)

    def history_root(self) -> Path:
        return Path(self.history_dir) if self.history_dir else config_dir() / "sessions"

    def api_key(self, provider: str | None = None) -> str | None:
        """Cle API d'un fournisseur : env d'abord, puis fichier (fallback)."""
        pid = provider or self.provider
        env_name = ENV_KEYS.get(pid, "")
        if env_name and os.environ.get(env_name):
            return os.environ[env_name]
        return self.keys.get(pid)

    def base_url(self, provider: str | None = None) -> str:
        pid = provider or self.provider
        info = PROVIDERS.get(pid)
        if not info:
            raise ZAgentError(f"fournisseur inconnu : {pid}")
        return info["base_url"]

    def model_list(self, provider: str | None = None) -> list[dict[str, str]]:
        pid = provider or self.provider
        return PROVIDERS.get(pid, {}).get("models", [])

    def to_dict(self) -> dict[str, Any]:
        d = asdict(self)
        d.pop("keys", None)  # jamais de secret dans le fichier
        return d

    @classmethod
    def from_dict(cls, data: dict[str, Any]) -> "Config":
        valid = {f for f in cls.__dataclass_fields__}  # type: ignore[attr-defined]
        return cls(**{k: v for k, v in data.items() if k in valid})


def load_config() -> Config:
    """Charge la configuration depuis le fichier, sinon valeurs par defaut."""
    path = config_path()
    if path.exists():
        try:
            data = json.loads(path.read_text(encoding="utf-8"))
            return Config.from_dict(data)
        except (json.JSONDecodeError, TypeError):
            # fichier corrompu : on garde les defauts
            return Config()
    return Config()


def save_config(cfg: Config) -> None:
    """Persiste la configuration (sans les secrets)."""
    path = config_path()
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(
        json.dumps(cfg.to_dict(), indent=2, ensure_ascii=False) + "\n",
        encoding="utf-8",
    )
