"""Tests unitaires des outils : lecture, ecriture, edition, recherche, todos."""

from __future__ import annotations

from pathlib import Path

import pytest

from zagent.core.security import SecurityPolicy
from zagent.core.types import ToolCall
from zagent.tools.base import (
    EditFileTool,
    ListDirTool,
    ReadFileTool,
    SearchInFilesTool,
    ToolContext,
    UpdateTodosTool,
    WriteFileTool,
    truncate,
    unified_diff,
)


@pytest.fixture()
def ctx(tmp_path: Path) -> ToolContext:
    (tmp_path / "src").mkdir()
    (tmp_path / "src" / "app.py").write_text(
        "def add(a, b):\n    return a + b\n", encoding="utf-8"
    )
    (tmp_path / "src" / "util.py").write_text(
        "VALUE = 42\n", encoding="utf-8"
    )
    policy = SecurityPolicy(root=tmp_path)
    return ToolContext(
        policy=policy,
        root=tmp_path,
        todos=[],
        propositions=[],
        confirm_handler=lambda prop: True,  # auto-accept pour les tests
    )


def call(name: str, **args) -> ToolCall:
    return ToolCall(id="t1", name=name, arguments=args)


class TestReadFile:
    def test_lecture_simple(self, ctx):
        out = ReadFileTool().run(call("read_file", path="src/app.py"), ctx)
        assert "def add" in out
        assert "1 |" in out

    def test_offset_et_limit(self, ctx):
        out = ReadFileTool().run(
            call("read_file", path="src/app.py", offset=2, limit=1), ctx
        )
        assert "return a + b" in out
        assert "def add" not in out

    def test_fichier_inexistant(self, ctx):
        out = ReadFileTool().run(call("read_file", path="rien.py"), ctx)
        assert "introuvable" in out

    def test_chemin_refuse(self, ctx, tmp_path):
        from zagent.core.types import SecurityError

        outside = tmp_path.parent / "secret.txt"
        outside.write_text("secret", encoding="utf-8")
        with pytest.raises(SecurityError):
            ReadFileTool().run(call("read_file", path=str(outside)), ctx)


class TestWriteFile:
    def test_creation_confirmee(self, ctx, tmp_path):
        out = WriteFileTool().run(
            call("write_file", path="src/new.py", content="X = 1\n"), ctx
        )
        assert (tmp_path / "src" / "new.py").read_text(encoding="utf-8") == "X = 1\n"
        assert "cree" in out

    def test_creation_refusee(self, ctx, tmp_path):
        ctx.confirm_handler = lambda prop: False
        out = WriteFileTool().run(
            call("write_file", path="src/new.py", content="X = 1\n"), ctx
        )
        assert not (tmp_path / "src" / "new.py").exists()
        assert "annulee" in out

    def test_mode_auto_ecrit_sans_confirmation(self, ctx, tmp_path):
        ctx.policy.set_mode("write", "auto")
        ctx.confirm_handler = lambda prop: (_ for _ in ()).throw(AssertionError("ne doit pas demander"))
        WriteFileTool().run(call("write_file", path="auto.py", content="ok\n"), ctx)
        assert (tmp_path / "auto.py").exists()


class TestEditFile:
    def test_edition_unique(self, ctx, tmp_path):
        out = EditFileTool().run(
            call(
                "edit_file",
                path="src/app.py",
                old_text="return a + b",
                new_text="return a + b  # somme",
            ),
            ctx,
        )
        text = (tmp_path / "src" / "app.py").read_text(encoding="utf-8")
        assert "# somme" in text
        assert "appliquee" in out

    def test_old_text_introuvable(self, ctx):
        out = EditFileTool().run(
            call("edit_file", path="src/app.py", old_text="ZZZ", new_text="A"),
            ctx,
        )
        assert "introuvable" in out

    def test_old_text_ambigu(self, ctx, tmp_path):
        (tmp_path / "dup.py").write_text("mot\nmot\n", encoding="utf-8")
        out = EditFileTool().run(
            call("edit_file", path="dup.py", old_text="mot", new_text="autre"), ctx
        )
        assert "ambigu" in out

    def test_edition_refusee(self, ctx, tmp_path):
        ctx.confirm_handler = lambda prop: False
        out = EditFileTool().run(
            call("edit_file", path="src/app.py", old_text="add", new_text="add2"), ctx
        )
        assert "annulee" in out
        assert "def add(" in (tmp_path / "src" / "app.py").read_text(encoding="utf-8")


class TestListDir:
    def test_liste_racine(self, ctx):
        out = ListDirTool().run(call("list_dir", path="."), ctx)
        assert "D src" in out
        assert "F app.py" not in out  # fichiers des sous-dossiers non listes

    def test_liste_sous_dossier(self, ctx):
        out = ListDirTool().run(call("list_dir", path="src"), ctx)
        assert "app.py" in out
        assert "util.py" in out


class TestSearchInFiles:
    def test_recherche_trouve(self, ctx):
        out = SearchInFilesTool().run(call("search_in_files", query="add"), ctx)
        assert "src/app.py:1:" in out

    def test_recherche_glob(self, ctx):
        out = SearchInFilesTool().run(
            call("search_in_files", query="42", glob="*.py"), ctx
        )
        assert "src/util.py:1:" in out

    def test_recherche_aucun_resultat(self, ctx):
        out = SearchInFilesTool().run(call("search_in_files", query="zzzz"), ctx)
        assert "aucune concordance" in out


class TestUpdateTodos:
    def test_remplacement_complet(self, ctx):
        out = UpdateTodosTool().run(
            call(
                "update_todos",
                todos=[
                    {"text": "lire les fichiers", "done": True},
                    {"text": "corriger le bug", "active": True},
                    {"text": "relancer les tests"},
                ],
            ),
            ctx,
        )
        assert "3 taches" in out
        assert len(ctx.todos) == 3
        assert ctx.todos[0]["done"] is True
        assert ctx.todos[1]["active"] is True


class TestRunCommand:
    def test_commande_echo(self, ctx):
        from zagent.tools.base import RunCommandTool

        out = RunCommandTool().run(call("run_command", command="echo ok-zagent"), ctx)
        assert "ok-zagent" in out
        assert "code de retour : 0" in out

    def test_commande_interdite(self, ctx):
        from zagent.core.types import SecurityError
        from zagent.tools.base import RunCommandTool

        with pytest.raises(SecurityError):
            RunCommandTool().run(call("run_command", command="format C:"), ctx)

    def test_commande_refusee_par_confirmation(self, ctx):
        from zagent.tools.base import RunCommandTool

        ctx.confirm_handler = lambda prop: False
        out = RunCommandTool().run(call("run_command", command="echo nope"), ctx)
        assert "annulee" in out


class TestUtilitaires:
    def test_truncate_court(self):
        assert truncate("abc") == "abc"

    def test_truncate_long(self):
        out = truncate("a" * 9000)
        assert len(out) < 9000
        assert "tronquee" in out

    def test_unified_diff_contenu(self):
        diff = unified_diff("a\n", "b\n", "f.txt")
        assert "-a" in diff and "+b" in diff and "f.txt" in diff
