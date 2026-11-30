"""Tests unitaires : session, configuration, client API, types."""

from __future__ import annotations

import json
from pathlib import Path

import pytest

from zagent.core.config import Config, config_path, load_config, save_config
from zagent.core.session import Session, list_sessions, load_session
from zagent.core.types import ToolCall, ToolResult
from zagent.providers.client import ChatClient, RetryingClient


class TestSession:
    def test_nouvelle_session_vide(self):
        s = Session()
        assert s.messages == []
        assert len(s.id) == 12

    def test_persistence_roundtrip(self, tmp_path: Path):
        s = Session(title="demo", provider="zai", model="glm-4.7")
        s.append({"role": "user", "content": "bonjour"})
        s.append({"role": "assistant", "content": "salut"})
        path = s.save(tmp_path)
        charge = load_session(s.id, tmp_path)
        assert charge is not None
        assert charge.title == "demo"
        assert len(charge.messages) == 2
        assert charge.provider == "zai"

    def test_list_sessions(self, tmp_path: Path):
        s1 = Session(title="ancienne")
        s1.created = 100.0
        s1.save(tmp_path)
        s2 = Session(title="recente")
        s2.created = 200.0
        s2.save(tmp_path)
        sessions = list_sessions(tmp_path)
        assert len(sessions) == 2
        assert sessions[0]["title"] == "recente"  # tri descendant

    def test_compaction_de_contexte(self):
        s = Session()
        for i in range(100):
            s.append({"role": "user", "content": f"message numero {i}"})
        s.append({"role": "assistant", "content": "final"})
        summary = s.compact_context()
        assert summary is not None
        assert "[resume de contexte compacte]" in s.messages[0]["content"]
        assert len(s.messages) == 21  # 1 resume + 20 recents

    def test_compaction_inutile_sous_seuil(self):
        s = Session()
        for i in range(10):
            s.append({"role": "user", "content": f"m{i}"})
        assert s.compact_context() is None

    def test_resume_inclut_outils_et_erreurs(self):
        s = Session()
        s.append({"role": "user", "content": "corrige le bug"})
        s.append(
            {
                "role": "assistant",
                "content": None,
                "tool_calls": [
                    {"id": "1", "type": "function", "function": {"name": "read_file", "arguments": "{}"}},
                    {"id": "2", "type": "function", "function": {"name": "write_file", "arguments": "{}"}},
                ],
            }
        )
        s.append({"role": "tool", "content": "erreur : fichier verrouille"})
        s.append({"role": "assistant", "content": "ok"})
        summary = Session._build_summary(s.messages)
        assert "read_file (1)" in summary
        assert "write_file (1)" in summary
        assert "erreur" in summary

    def test_estimation_tokens(self):
        s = Session()
        s.append({"role": "user", "content": "a" * 400})  # ~100 tokens
        s.append({"role": "assistant", "content": None, "tool_calls": [{"id": "1"}]})
        assert s.token_estimate() >= 100


class TestConfig:
    def test_save_sans_secrets(self, tmp_path: Path, monkeypatch):
        import zagent.core.config as cfg_mod

        monkeypatch.setattr(cfg_mod, "config_dir", lambda: tmp_path)
        cfg = Config(provider="zai", model="glm-4.7-flash")
        cfg.keys["zai"] = "sk-secret-a-ne-pas-ecrire"
        save_config(cfg)
        data = json.loads((tmp_path / "config.json").read_text(encoding="utf-8"))
        assert "keys" not in data
        assert "sk-secret" not in json.dumps(data)

    def test_cle_depuis_environnement(self, monkeypatch):
        monkeypatch.setenv("ZAI_API_KEY", "sk-env-123")
        cfg = Config(provider="zai")
        assert cfg.api_key() == "sk-env-123"

    def test_cle_depuis_fichier_fallback(self):
        cfg = Config(provider="zai")
        cfg.keys["zai"] = "sk-file"
        assert cfg.api_key() == "sk-file"

    def test_base_url_fournisseur_inconnu(self):
        cfg = Config(provider="inconnu")
        from zagent.core.types import ZAgentError

        with pytest.raises(ZAgentError):
            cfg.base_url()

    def test_from_dict_ignore_cles_inconnues(self):
        cfg = Config.from_dict({"provider": "groq", "pirate": "x"})
        assert cfg.provider == "groq"


class TestToolCallApi:
    def test_from_api_arguments_json(self):
        tc = ToolCall.from_api(
            {
                "id": "call_9",
                "function": {"name": "read_file", "arguments": '{"path": "x.py"}'},
            }
        )
        assert tc.id == "call_9"
        assert tc.name == "read_file"
        assert tc.arguments == {"path": "x.py"}

    def test_from_api_arguments_vides(self):
        tc = ToolCall.from_api(
            {"id": "c", "function": {"name": "list_dir", "arguments": ""}}
        )
        assert tc.arguments == {}

    def test_result_to_api(self):
        r = ToolResult(call_id="c1", content="ok", ok=True)
        assert r.to_api() == {"role": "tool", "tool_call_id": "c1", "content": "ok"}


class TestChatClientParsing:
    """Parsing SSE sans reseau : on teste _parse_sse_event directement."""

    def _client(self):
        return ChatClient("http://x", "k", "m")

    def test_delta_texte(self):
        ev = self._client()._parse_sse_event(
            json.dumps({"choices": [{"delta": {"content": "bonjour"}}]})
        )
        assert ev == {"type": "delta", "text": "bonjour"}

    def test_tool_call_fragmente(self):
        # les fournisseurs envoient les arguments en fragments concatenees
        events = [
            self._client()._parse_sse_event(
                json.dumps(
                    {
                        "choices": [
                            {
                                "delta": {
                                    "tool_calls": [
                                        {
                                            "index": 0,
                                            "id": "call_1",
                                            "function": {"name": "read", "arguments": '{"pa'},
                                        }
                                    ]
                                }
                            }
                        ]
                    }
                )
            ),
            self._client()._parse_sse_event(
                json.dumps(
                    {
                        "choices": [
                            {
                                "delta": {
                                    "tool_calls": [
                                        {"index": 0, "function": {"arguments": 'th": "x"}'}}
                                    ]
                                }
                            }
                        ]
                    }
                )
            ),
        ]
        # le premier fragment porte l'id : evenement emis des qu'un id existe
        assert events[0]["type"] == "tool_calls"
        assert events[0]["calls"][0]["function"]["arguments"] == '{"pa'

    def test_usage(self):
        ev = self._client()._parse_sse_event(
            json.dumps({"usage": {"prompt_tokens": 10, "completion_tokens": 5}})
        )
        assert ev["type"] == "usage"

    def test_done_ignore(self):
        assert self._client()._parse_sse_event("[DONE]") is None

    def test_json_invalide_ignore(self):
        assert self._client()._parse_sse_event("{pas du json") is None


class TestRetryingClient:
    def test_repli_apres_erreurs(self):
        client = RetryingClient(
            "http://x", "k", "glm-4.7", fallback_model="glm-4.7-flash", max_retries=1
        )

        calls = {"n": 0}

        class FakeResp:
            status_code = 503
            text = "overloaded"

            def json(self):
                raise ValueError

        class FailingSession:
            def post(self, *a, **kw):
                calls["n"] += 1
                # reponse 503 -> ChatClient.chat leve ProviderError (retryable)
                return FakeResp()

        client._session = FailingSession()

        from zagent.core.types import ProviderError

        got = []
        try:
            for ev in client.chat_with_retry([{"role": "user", "content": "x"}]):
                got.append(ev)
        except ProviderError:
            pass
        # apres echec du modele principal, le repli est branche
        assert client.model == "glm-4.7-flash"
        assert calls["n"] >= 1

    def test_erreur_permanente_levee_sans_repli(self):
        client = RetryingClient(
            "http://x", "k", "glm-4.7", fallback_model="glm-4.7-flash", max_retries=3
        )

        class AuthResp:
            status_code = 401
            text = "bad key"

            def json(self):
                raise ValueError

        class AuthSession:
            def post(self, *a, **kw):
                return AuthResp()

        client._session = AuthSession()

        from zagent.core.types import ProviderError

        with pytest.raises(ProviderError) as excinfo:
            list(client.chat_with_retry([{"role": "user", "content": "x"}]))
        assert "cle API" in str(excinfo.value) or "401" in str(excinfo.value)
        assert client.model == "glm-4.7"  # pas de repli sur une erreur 401

    def test_succes_direct_sans_repli(self):
        client = RetryingClient(
            "http://x", "k", "glm-4.7", fallback_model="glm-4.7-flash", max_retries=2
        )

        class OkChunk:
            status_code = 200

            def iter_content(self, chunk_size=None):
                yield b'data: {"choices": [{"delta": {"content": "bonjour"}}]}\n\n'
                yield b"data: [DONE]\n\n"

        class OkSession:
            def post(self, *a, **kw):
                return OkChunk()

        client._session = OkSession()
        events = list(
            client.chat_with_retry([{"role": "user", "content": "x"}])
        )
        assert any(e["type"] == "delta" for e in events)
        assert client.model == "glm-4.7"
