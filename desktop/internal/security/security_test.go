// Tests : securite (fidele a tests/test_security.py du Python).
package security

import (
	"path/filepath"
	"strings"
	"testing"
)

func newPolicy(t *testing.T, read, write, shell string) *Policy {
	t.Helper()
	root := t.TempDir()
	abs, err := filepath.Abs(root)
	if err != nil {
		t.Fatal(err)
	}
	return New(abs, read, write, shell)
}

func TestResolveInsideRoot(t *testing.T) {
	p := newPolicy(t, "auto", "confirm", "confirm")
	path, err := p.ResolveRead("src/main.go")
	if err != nil {
		t.Fatal(err)
	}
	if !strings.HasPrefix(path, p.Root) {
		t.Fatalf("chemin hors racine : %s", path)
	}
}

func TestResolveOutsideRootRefuse(t *testing.T) {
	p := newPolicy(t, "auto", "confirm", "confirm")
	_, err := p.ResolveRead("../autre/chose.txt")
	if err == nil {
		t.Fatal("chemin hors racine accepte")
	}
	if !strings.Contains(err.Error(), "hors de la racine") {
		t.Fatalf("message inattendu : %v", err)
	}
}

func TestForbiddenDirRefuse(t *testing.T) {
	p := newPolicy(t, "auto", "confirm", "confirm")
	_, err := p.ResolveWrite(".git/config")
	if err == nil {
		t.Fatal("ecriture dans .git acceptee")
	}
	if !strings.Contains(err.Error(), "protege") {
		t.Fatalf("message inattendu : %v", err)
	}
	for _, dir := range []string{"node_modules/x", "__pycache__/x", "windows/x", "system32/x"} {
		if _, err := p.ResolveWrite(dir); err == nil {
			t.Fatalf("ecriture dans %s acceptee", dir)
		}
	}
}

func TestRequiresConfirmation(t *testing.T) {
	p := newPolicy(t, "auto", "confirm", "deny")
	if p.RequiresConfirmation("read") {
		t.Fatal("lecture en auto ne doit pas demander de confirmation")
	}
	if !p.RequiresConfirmation("write") {
		t.Fatal("ecriture en confirm doit demander une confirmation")
	}
	if p.RequiresConfirmation("shell") {
		t.Fatal("shell en deny n'est jamais execute : pas de confirmation")
	}
}

func TestSetModeValide(t *testing.T) {
	p := newPolicy(t, "auto", "confirm", "confirm")
	if err := p.SetMode("write", "auto"); err != nil {
		t.Fatal(err)
	}
	if p.Mode("write") != "auto" {
		t.Fatalf("mode non applique : %s", p.Mode("write"))
	}
	if err := p.SetMode("write", "bizarre"); err == nil {
		t.Fatal("mode inconnu accepte")
	}
	if err := p.SetMode("categorie", "auto"); err == nil {
		t.Fatal("categorie inconnue acceptee")
	}
}

func TestCheckCommand(t *testing.T) {
	p := newPolicy(t, "auto", "confirm", "confirm")
	// commandes interdites
	for _, bad := range []string{"format c:", "regedit", "shutdown /s",
		"taskkill /f /im x.exe", "del /f fichier.txt"} {
		if err := p.CheckCommand(bad); err == nil {
			t.Fatalf("commande interdite acceptee : %s", bad)
		}
	}
	// commandes autorisees
	for _, ok := range []string{"python -m pytest", "git status", "npm test"} {
		if err := p.CheckCommand(ok); err != nil {
			t.Fatalf("commande utile refusee : %s (%v)", ok, err)
		}
	}
	// vide
	if err := p.CheckCommand("   "); err == nil {
		t.Fatal("commande vide acceptee")
	}
	// powershell -encodedcommand interdit
	if err := p.CheckCommand("powershell -encodedcommand AAAA"); err == nil {
		t.Fatal("encodedcommand accepte")
	}
	// suppression recursive de racine interdite
	if err := p.CheckCommand("rm -rf /"); err == nil {
		t.Fatal("rm -rf / accepte")
	}
	if err := p.CheckCommand("Remove-Item / -Recurse"); err == nil {
		t.Fatal("remove-item accepte")
	}
}
