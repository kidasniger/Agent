"""Tests unitaires de la politique de securite."""

from __future__ import annotations

from pathlib import Path

import pytest

from zagent.core.security import SecurityPolicy
from zagent.core.types import SecurityError


@pytest.fixture()
def policy(tmp_path: Path) -> SecurityPolicy:
    (tmp_path / "src").mkdir()
    (tmp_path / "src" / "app.py").write_text("print('hello')\n", encoding="utf-8")
    (tmp_path / "node_modules").mkdir()
    return SecurityPolicy(root=tmp_path)


class TestChemins:
    def test_lecture_dans_racine_ok(self, policy, tmp_path):
        resolved = policy.resolve_read("src/app.py")
        assert resolved == (tmp_path / "src" / "app.py").resolve()

    def test_lecture_absolu_dans_racine_ok(self, policy, tmp_path):
        resolved = policy.resolve_read(str(tmp_path / "src" / "app.py"))
        assert resolved.is_file()

    def test_lecture_hors_racine_refusee(self, policy):
        with pytest.raises(SecurityError):
            policy.resolve_read("../../etc/passwd")

    def test_chemin_absolu_hors_racine_refuse(self, policy):
        with pytest.raises(SecurityError):
            policy.resolve_read("/etc/passwd")

    def test_ecriture_traversant_node_modules_refusee(self, policy):
        with pytest.raises(SecurityError):
            policy.resolve_write("node_modules/pkg/index.js")

    def test_ecriture_dans_git_refusee(self, policy):
        with pytest.raises(SecurityError):
            policy.resolve_write(".git/config")

    def test_lecture_racine_meme_chemin_ok(self, policy, tmp_path):
        resolved = policy.resolve_read(".")
        assert resolved == tmp_path.resolve()


class TestCommandes:
    def test_commande_benigne_autorisee(self, policy):
        policy.check_command("python -m pytest -q")

    def test_format_interdit(self, policy):
        with pytest.raises(SecurityError):
            policy.check_command("format C:")

    def test_shutdown_interdit(self, policy):
        with pytest.raises(SecurityError):
            policy.check_command("shutdown /s")

    def test_reg_interdit(self, policy):
        with pytest.raises(SecurityError):
            policy.check_command("reg add HKLM\\Software /v x")

    def test_rm_rf_racine_interdit(self, policy):
        with pytest.raises(SecurityError):
            policy.check_command("rm -rf /")

    def test_commande_vide_refusee(self, policy):
        with pytest.raises(SecurityError):
            policy.check_command("   ")

    def test_encodedcommand_interdit(self, policy):
        with pytest.raises(SecurityError):
            policy.check_command("powershell -EncodedCommand AAAA")


class TestModes:
    def test_modes_defaut(self, policy):
        assert policy.requires_confirmation("read") is False
        assert policy.requires_confirmation("write") is True
        assert policy.requires_confirmation("shell") is True

    def test_changement_de_mode(self, policy):
        policy.set_mode("write", "auto")
        assert policy.requires_confirmation("write") is False
        policy.set_mode("shell", "deny")
        assert policy.modes["shell"] == "deny"

    def test_mode_inconnu_refuse(self, policy):
        with pytest.raises(ValueError):
            policy.set_mode("write", "peut-etre")

    def test_categorie_inconnue_refuse(self, policy):
        with pytest.raises(ValueError):
            policy.set_mode("reseau", "auto")
