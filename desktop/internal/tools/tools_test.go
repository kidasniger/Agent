// Tests : outils (lecture, ecriture avec confirmation, edition, recherche,
// todos) - fidele aux tests Python test_tools.py.
package tools

import (
	"os"
	"path/filepath"
	"strings"
	"testing"

	"zagent/desktop/internal/security"
)

type fixture struct {
	root string
	pol  *security.Policy
	ctx  *Context
	box  *Toolbox
}

func setup(t *testing.T, writeMode string, confirm func(Proposition) bool) *fixture {
	t.Helper()
	root := t.TempDir()
	abs, err := filepath.Abs(root)
	if err != nil {
		t.Fatal(err)
	}
	pol := security.New(abs, "auto", writeMode, "confirm")
	ctx := &Context{Policy: pol, Root: abs, ConfirmHandler: confirm}
	box := BuildToolbox(ctx)
	return &fixture{root: abs, pol: pol, ctx: ctx, box: box}
}

func call(name string, args map[string]any) ToolCall {
	return ToolCall{ID: "c1", Name: name, Arguments: args}
}

func TestReadFileNumerote(t *testing.T) {
	f := setup(t, "confirm", nil)
	os.WriteFile(filepath.Join(f.root, "notes.txt"), []byte("alpha\nbeta\n"), 0o644)
	res := f.box.Execute(call("read_file", map[string]any{"path": "notes.txt"}))
	if !res.OK {
		t.Fatal(res.Content)
	}
	for _, want := range []string{"fichier : notes.txt (2 lignes)", "   1 | alpha", "   2 | beta"} {
		if !strings.Contains(res.Content, want) {
			t.Fatalf("attendu %q dans : %s", want, res.Content)
		}
	}
}

func TestReadFileIntrouvable(t *testing.T) {
	f := setup(t, "confirm", nil)
	res := f.box.Execute(call("read_file", map[string]any{"path": "absent.txt"}))
	if !res.OK || !strings.Contains(res.Content, "fichier introuvable") {
		t.Fatalf("attendu fichier introuvable : %s", res.Content)
	}
}

func TestReadFileOffsetLimit(t *testing.T) {
	f := setup(t, "confirm", nil)
	os.WriteFile(filepath.Join(f.root, "n.txt"), []byte("1\n2\n3\n4\n5\n"), 0o644)
	res := f.box.Execute(call("read_file", map[string]any{"path": "n.txt", "offset": 2.0, "limit": 2.0}))
	if !strings.Contains(res.Content, "   2 | 2") || strings.Contains(res.Content, "   4 | 4") {
		t.Fatalf("plage 2-3 mal lue : %s", res.Content)
	}
}

func TestListDir(t *testing.T) {
	f := setup(t, "confirm", nil)
	os.MkdirAll(filepath.Join(f.root, "src"), 0o755)
	os.WriteFile(filepath.Join(f.root, "a.txt"), []byte("x"), 0o644)
	res := f.box.Execute(call("list_dir", map[string]any{}))
	if !res.OK {
		t.Fatal(res.Content)
	}
	if !strings.Contains(res.Content, "D src") || !strings.Contains(res.Contains(), "F a.txt") {
		t.Fatalf("liste incomplete : %s", res.Content)
	}
}

// Contains : raccourci de lecture du champ Content (lisibilite des tests).
func (r ToolResult) Contains() string { return r.Content }

func TestWriteFileConfirmRefuse(t *testing.T) {
	var seen *Proposition
	f := setup(t, "confirm", func(p Proposition) bool {
		cp := p
		seen = &cp
		return false // utilisateur refuse
	})
	res := f.box.Execute(call("write_file", map[string]any{"path": "x.txt", "content": "non"}))
	if _, err := os.Stat(filepath.Join(f.root, "x.txt")); err == nil {
		t.Fatal("fichier ecrit malgre le refus")
	}
	if !strings.Contains(res.Content, "annulee par l'utilisateur") {
		t.Fatalf("message inattendu : %s", res.Content)
	}
	if seen == nil || seen.Kind != "create" {
		t.Fatal("proposition non presentee")
	}
}

func TestWriteFileAccepte(t *testing.T) {
	f := setup(t, "confirm", func(p Proposition) bool { return true })
	res := f.box.Execute(call("write_file", map[string]any{"path": "x.txt", "content": "oui\n"}))
	if !res.OK {
		t.Fatal(res.Content)
	}
	data, _ := os.ReadFile(filepath.Join(f.root, "x.txt"))
	if string(data) != "oui\n" {
		t.Fatalf("contenu ecrit inattendu : %q", data)
	}
	if !strings.Contains(res.Content, "cree") {
		t.Fatalf("creation non annoncee : %s", res.Content)
	}
}

func TestWriteFileAuto(t *testing.T) {
	f := setup(t, "auto", func(Proposition) bool {
		t.Fatal("confirmation demandee en mode auto")
		return false
	})
	res := f.box.Execute(call("write_file", map[string]any{"path": "y.txt", "content": "z"}))
	if !res.OK {
		t.Fatal(res.Content)
	}
}

func TestEditFileUnique(t *testing.T) {
	f := setup(t, "confirm", func(p Proposition) bool { return true })
	os.WriteFile(filepath.Join(f.root, "e.txt"), []byte("avant\napres\n"), 0o644)
	res := f.box.Execute(call("edit_file", map[string]any{
		"path": "e.txt", "old_text": "avant", "new_text": "modifie",
	}))
	if !res.OK || !strings.Contains(res.Content, "edition appliquee") {
		t.Fatalf("edition refusee : %s", res.Content)
	}
	data, _ := os.ReadFile(filepath.Join(f.root, "e.txt"))
	if string(data) != "modifie\napres\n" {
		t.Fatalf("contenu inattendu : %q", data)
	}
}

func TestEditFileAmbigu(t *testing.T) {
	f := setup(t, "auto", nil)
	os.WriteFile(filepath.Join(f.root, "e.txt"), []byte("mot\nmot\nmot\n"), 0o644)
	res := f.box.Execute(call("edit_file", map[string]any{
		"path": "e.txt", "old_text": "mot", "new_text": "x",
	}))
	if !strings.Contains(res.Content, "3 fois") && !strings.Contains(res.Content, "edition ambigue") {
		t.Fatalf("ambiguite non detectee : %s", res.Content)
	}
}

func TestEditFileIntrouvable(t *testing.T) {
	f := setup(t, "auto", nil)
	os.WriteFile(filepath.Join(f.root, "e.txt"), []byte("a\n"), 0o644)
	res := f.box.Execute(call("edit_file", map[string]any{
		"path": "e.txt", "old_text": "zzz", "new_text": "x",
	}))
	if !strings.Contains(res.Content, "old_text introuvable") {
		t.Fatalf("message inattendu : %s", res.Content)
	}
}

func TestSearchInFiles(t *testing.T) {
	f := setup(t, "confirm", nil)
	os.MkdirAll(filepath.Join(f.root, "src"), 0o755)
	os.WriteFile(filepath.Join(f.root, "src", "a.py"), []byte("def juste():\n    return 1\n"), 0o644)
	os.WriteFile(filepath.Join(f.root, "src", "b.py"), []byte("x = 2\n"), 0o644)
	res := f.box.Execute(call("search_in_files", map[string]any{"query": "JUSTE"}))
	if !res.OK {
		t.Fatal(res.Content)
	}
	if !strings.Contains(res.Content, "src/a.py:1:") {
		t.Fatalf("concordance absente : %s", res.Content)
	}
	if strings.Contains(res.Content, "b.py") {
		t.Fatalf("concordance en trop : %s", res.Content)
	}
}

func TestSearchInFilesGlob(t *testing.T) {
	f := setup(t, "confirm", nil)
	os.WriteFile(filepath.Join(f.root, "a.py"), []byte("mot\n"), 0o644)
	os.WriteFile(filepath.Join(f.root, "b.txt"), []byte("mot\n"), 0o644)
	res := f.box.Execute(call("search_in_files", map[string]any{"query": "mot", "glob": "*.py"}))
	if strings.Contains(res.Content, "b.txt") {
		t.Fatalf("filtre glob ignore : %s", res.Content)
	}
}

func TestUpdateTodos(t *testing.T) {
	f := setup(t, "confirm", nil)
	res := f.box.Execute(call("update_todos", map[string]any{
		"todos": []any{
			map[string]any{"text": "etape 1", "done": true},
			map[string]any{"text": "etape 2", "active": true},
		},
	}))
	if !strings.Contains(res.Content, "2 taches enregistrees") {
		t.Fatalf("message inattendu : %s", res.Content)
	}
	if len(f.ctx.Todos) != 2 {
		t.Fatalf("todos non stockees : %v", f.ctx.Todos)
	}
	if f.ctx.Todos[0]["done"] != true || f.ctx.Todos[1]["active"] != true {
		t.Fatalf("etats non reportes : %v", f.ctx.Todos)
	}
}

func TestRunCommandRefuse(t *testing.T) {
	f := setup(t, "auto", nil)
	res := f.box.Execute(call("run_command", map[string]any{"command": "format c:"}))
	if res.OK {
		t.Fatalf("commande interdite executee : %s", res.Content)
	}
	if !strings.Contains(res.Content, "commande interdite") {
		t.Fatalf("message inattendu : %s", res.Content)
	}
}

func TestRunCommandEcho(t *testing.T) {
	// shell en mode confirm : le handler accepte (comme l'utilisateur)
	f := setup(t, "auto", func(Proposition) bool { return true })
	f.ctx.Policy.SetMode("shell", "confirm")
	res := f.box.Execute(call("run_command", map[string]any{"command": "echo bonjour"}))
	if !res.OK {
		t.Fatal(res.Content)
	}
	if !strings.Contains(res.Content, "bonjour") {
		t.Fatalf("sortie absente : %s", res.Content)
	}
	if !strings.Contains(res.Content, "code de retour : 0") {
		t.Fatalf("code de retour absent : %s", res.Content)
	}
}

func TestExecuteOutilInconnu(t *testing.T) {
	f := setup(t, "confirm", nil)
	res := f.box.Execute(call("outil_x", map[string]any{}))
	if res.OK || !strings.Contains(res.Content, "outil inconnu") {
		t.Fatalf("outil inconnu accepte : %s", res.Content)
	}
}

func TestSchemasComplets(t *testing.T) {
	f := setup(t, "confirm", nil)
	schemas := f.box.Schemas()
	if len(schemas) != 7 {
		t.Fatalf("attendu 7 outils, eu %d", len(schemas))
	}
	seen := map[string]bool{}
	for _, s := range schemas {
		fn := s["function"].(map[string]any)
		name := fn["name"].(string)
		seen[name] = true
		if fn["description"] == "" {
			t.Fatalf("outil sans description : %s", name)
		}
	}
	for _, want := range []string{"read_file", "write_file", "edit_file",
		"list_dir", "search_in_files", "run_command", "update_todos"} {
		if !seen[want] {
			t.Fatalf("outil absent : %s", want)
		}
	}
}

func TestParseToolCallPayload(t *testing.T) {
	tc := ParseToolCallPayload(map[string]any{
		"id": "call-9",
		"function": map[string]any{
			"name":      "read_file",
			"arguments": `{"path":"a.txt","offset":3}`,
		},
	})
	if tc.ID != "call-9" || tc.Name != "read_file" {
		t.Fatalf("appel mal parse : %+v", tc)
	}
	if tc.Arguments["path"] != "a.txt" {
		t.Fatalf("arguments mal parses : %v", tc.Arguments)
	}
	// arguments non JSON : conserves bruts
	tc = ParseToolCallPayload(map[string]any{
		"function": map[string]any{"name": "x", "arguments": "{pas json"},
	})
	if tc.Arguments["_raw"] != "{pas json" {
		t.Fatalf("arguments bruts non conserves : %v", tc.Arguments)
	}
}
