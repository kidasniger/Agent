"""Client HTTP pour les API de chat OpenAI-compatibles (z.ai, OpenRouter, Groq, NIM).

Gere : requete POST /chat/completions, streaming SSE des tokens,
appels d'outils (function calling) et erreurs HTTP avec messages clairs.
"""

from __future__ import annotations

import json
import time
from typing import Any, Iterator

import requests

from ..core.types import ProviderError

REQUEST_TIMEOUT = (15, 300)  # (connexion, lecture) en secondes
SSE_TERMINATORS = "[DONE]"


class ChatClient:
    """Client minimal autour de POST {base}/chat/completions."""

    def __init__(self, base_url: str, api_key: str, model: str) -> None:
        self.base_url = base_url.rstrip("/")
        self.api_key = api_key
        self.model = model
        self._session = requests.Session()

    def _headers(self) -> dict[str, str]:
        return {
            "Authorization": f"Bearer {self.api_key}",
            "Content-Type": "application/json",
        }

    def chat(
        self,
        messages: list[dict[str, Any]],
        tools: list[dict[str, Any]] | None = None,
        temperature: float = 0.3,
        stream: bool = True,
    ) -> Iterator[dict[str, Any]]:
        """Yield des evenements de reponse :
        - {"type": "delta", "text": "..."} : fragment de texte
        - {"type": "tool_calls", "calls": [...]} : appels d'outils demandes
        - {"type": "usage", "prompt": n, "completion": n} : statistiques
        - {"type": "final"} : fin de reponse
        """
        payload: dict[str, Any] = {
            "model": self.model,
            "messages": messages,
            "temperature": temperature,
            "stream": stream,
        }
        if tools:
            payload["tools"] = tools
            payload["tool_choice"] = "auto"

        url = f"{self.base_url}/chat/completions"
        try:
            resp = self._session.post(
                url, headers=self._headers(), json=payload, timeout=REQUEST_TIMEOUT
            )
        except requests.RequestException as exc:
            raise ProviderError(f"reseau indisponible : {exc}") from exc

        if resp.status_code >= 400:
            raise ProviderError(self._explain(resp))

        if not stream:
            yield from self._consume_json(resp)
            return

        for line in self._iter_sse(resp):
            event = self._parse_sse_event(line)
            if event:
                yield event
        yield {"type": "final"}

    # ---- reponses non stream ----

    def _consume_json(self, resp: requests.Response) -> Iterator[dict[str, Any]]:
        try:
            data = resp.json()
        except ValueError as exc:
            raise ProviderError("reponse illisible du fournisseur") from exc
        choice = data.get("choices", [{}])[0]
        message = choice.get("message", {})
        if message.get("tool_calls"):
            yield {"type": "tool_calls", "calls": message["tool_calls"]}
        elif message.get("content"):
            yield {"type": "delta", "text": message["content"]}
        usage = data.get("usage") or {}
        yield {
            "type": "usage",
            "prompt": usage.get("prompt_tokens", 0),
            "completion": usage.get("completion_tokens", 0),
        }
        yield {"type": "final"}

    # ---- SSE ----

    def _iter_sse(self, resp: requests.Response) -> Iterator[str]:
        """Lignes 'data: ...' du flux SSE."""
        buffer = b""
        for chunk in resp.iter_content(chunk_size=None):
            buffer += chunk
            while b"\n" in buffer:
                raw, buffer = buffer.split(b"\n", 1)
                line = raw.decode("utf-8", errors="replace").strip()
                if line.startswith("data:"):
                    yield line[5:].strip()

    def _parse_sse_event(self, data_str: str) -> dict[str, Any] | None:
        """Traduit une ligne SSE JSON en evenement interne."""
        if data_str == SSE_TERMINATORS:
            return None
        try:
            data = json.loads(data_str)
        except json.JSONDecodeError:
            return None

        calls: list[dict[str, Any]] = []
        text_fragments: list[str] = []

        for choice in data.get("choices", []):
            delta = choice.get("delta", {}) or {}
            if delta.get("content"):
                text_fragments.append(delta["content"])
            for tc in delta.get("tool_calls", []) or []:
                idx = tc.get("index", 0)
                while len(calls) <= idx:
                    calls.append({"id": "", "function": {"name": "", "arguments": ""}})
                merged = calls[idx]
                if tc.get("id"):
                    merged["id"] = tc["id"]
                fn = tc.get("function", {}) or {}
                if fn.get("name"):
                    merged["function"]["name"] = merged["function"]["name"] + fn["name"] if merged["function"]["name"] and not fn.get("arguments") else fn["name"]
                if fn.get("arguments"):
                    merged["function"]["arguments"] += fn["arguments"]

        usage = data.get("usage") or {}
        if usage:
            return {
                "type": "usage",
                "prompt": usage.get("prompt_tokens", 0),
                "completion": usage.get("completion_tokens", 0),
            }
        if calls and any(c.get("id") for c in calls):
            return {"type": "tool_calls", "calls": [c for c in calls if c.get("id")]}
        if text_fragments:
            return {"type": "delta", "text": "".join(text_fragments)}
        return None

    # ---- erreurs ----

    @staticmethod
    def _explain(resp: requests.Response) -> str:
        status = resp.status_code
        try:
            body = resp.json()
            detail = body.get("error", {}).get("message") or json.dumps(body)[:300]
        except ValueError:
            detail = resp.text[:300]
        hints = {
            401: "cle API invalide ou absente",
            403: "acces refuse par le fournisseur",
            404: "modele introuvable sur ce fournisseur",
            429: "quota ou debit depasse",
        }
        hint = hints.get(status, "")
        msg = f"HTTP {status} : {detail}"
        if hint:
            msg += f" ({hint})"
        return msg


class RetryingClient(ChatClient):
    """Client avec nouvelle tentative simple et repli de modele."""

    def __init__(
        self,
        base_url: str,
        api_key: str,
        model: str,
        fallback_model: str | None = None,
        max_retries: int = 2,
    ) -> None:
        super().__init__(base_url, api_key, model)
        self.fallback_model = fallback_model
        self.max_retries = max_retries

    def chat_with_retry(self, messages, tools=None, temperature=0.3, stream=True):
        """chat() avec nouvelles tentatives, puis repli sur fallback_model.

        Les erreurs permanentes (401, 404...) sont levees immediatement.
        Les erreurs temporaires (429, 5xx, reseau) consument les tentatives ;
        une fois epuisees, on bascule sur le modele de repli s'il existe.
        """
        last_exc: ProviderError | None = None
        for attempt in range(self.max_retries):
            try:
                yield from self.chat(messages, tools, temperature, stream)
                return
            except ProviderError as exc:
                last_exc = exc
                if not self._is_retryable(exc):
                    raise  # erreur permanente : le repli n'aidera pas
                if attempt + 1 < self.max_retries:
                    time.sleep(1.5 * (attempt + 1))
        # tentatives epuisees : essai avec le modele de repli
        if self.fallback_model and last_exc is not None:
            self.model = self.fallback_model
            yield from self.chat(messages, tools, temperature, stream)
            return
        raise last_exc  # type: ignore[misc]

    @staticmethod
    def _is_retryable(exc: ProviderError) -> bool:
        text = str(exc).lower()
        return any(k in text for k in ("429", "503", "502", "timeout", "reseau"))
