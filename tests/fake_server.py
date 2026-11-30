"""Fournisseur HTTP local imitant l'API z.ai pour les tests de bout en bout.

Sert un flux SSE /chat/completions dont le scenario est programme :
  1. premier appel : le modele demande read_file
  2. deuxieme appel : le modele demande write_file
  3. troisieme appel : reponse finale en texte
"""

from __future__ import annotations

import json
import threading
from http.server import BaseHTTPRequestHandler, HTTPServer


def sse_chunk(delta: dict | None, finish: str | None = None) -> str:
    """Une ligne SSE conforme au format OpenAI."""
    choice: dict = {"index": 0, "delta": delta or {}, "finish_reason": finish}
    payload = {"choices": [choice]}
    return "data: " + json.dumps(payload, ensure_ascii=False) + "\n\n"


def sse_usage(prompt: int, completion: int) -> str:
    payload = {
        "choices": [],
        "usage": {"prompt_tokens": prompt, "completion_tokens": completion},
    }
    return "data: " + json.dumps(payload) + "\n\n"


class _Scenario:
    """Etat du scenario, isole par serveur (pas partage entre tests)."""

    def __init__(self) -> None:
        self.call_count = 0
        self.received: list[dict] = []


_scenarios: dict[int, _Scenario] = {}


def _scenario_for(server: object) -> _Scenario:
    key = id(server)
    if key not in _scenarios:
        _scenarios[key] = _Scenario()
    return _scenarios[key]


class FakeGLMHandler(BaseHTTPRequestHandler):
    """Scenario : read_file -> write_file -> reponse finale."""

    server: object = None  # renseigne par start_fake_server

    def do_POST(self):  # noqa: N802 - nom impose par http.server
        length = int(self.headers.get("Content-Length", 0))
        payload = json.loads(self.rfile.read(length) or b"{}")
        scenario = _scenario_for(self.server)
        scenario.call_count += 1
        scenario.received.append(payload)

        self.send_response(200)
        self.send_header("Content-Type", "text/event-stream")
        self.send_header("Transfer-Encoding", "chunked")
        self.end_headers()

        n = scenario.call_count
        if n == 1:
            # demande read_file
            args_read = json.dumps({"path": "calc.py"})
            self._send_chunks([
                sse_chunk({"tool_calls": [{"index": 0, "id": "call_1", "type": "function", "function": {"name": "read_file", "arguments": args_read}}]}),
                sse_chunk(None, "tool_calls"),
                sse_usage(120, 8),
            ])
        elif n == 2:
            # demande write_file avec nouveau contenu
            content = "def add(a, b):\n    return a + b\n"
            args_write = json.dumps({"path": "calc.py", "content": content})
            self._send_chunks([
                sse_chunk({"tool_calls": [{"index": 0, "id": "call_2", "type": "function", "function": {"name": "write_file", "arguments": args_write}}]}),
                sse_chunk(None, "tool_calls"),
                sse_usage(200, 12),
            ])
        else:
            # reponse finale
            self._send_chunks([
                sse_chunk({"role": "assistant", "content": "Le fichier calc.py a ete corrige : la fonction add retourne"}),
                sse_chunk({"content": " desormais la somme de a et b. Les tests passent."}),
                sse_chunk(None, "stop"),
                sse_usage(260, 40),
            ])

    def _send_chunks(self, chunks: list[str]) -> None:
        body = "".join(chunks) + "data: [DONE]\n\n"
        data = body.encode("utf-8")
        self.wfile.write(hex(len(data))[2:].encode() + b"\r\n" + data + b"\r\n")
        self.wfile.write(b"0\r\n\r\n")

    def log_message(self, *args):  # silence dans les tests
        return


def start_fake_server() -> tuple[HTTPServer, str]:
    """Demarre le serveur sur un port libre ; retourne (serveur, base_url)."""
    server = HTTPServer(("127.0.0.1", 0), FakeGLMHandler)
    url = f"http://127.0.0.1:{server.server_port}"
    thread = threading.Thread(target=server.serve_forever, daemon=True)
    thread.start()
    return server, url
