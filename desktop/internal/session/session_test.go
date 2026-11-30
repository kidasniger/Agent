// Tests : session - persistance, historique, compaction, resume.
package session

import (
	"strings"
	"testing"
)

func TestNewSessionID(t *testing.T) {
	s := New()
	if len(s.ID) != 12 {
		t.Fatalf("id inattendu : %q", s.ID)
	}
	s2 := New()
	if s.ID == s2.ID {
		t.Fatal("ids identiques pour deux sessions")
	}
}

func TestAppendEtAsAPI(t *testing.T) {
	s := New()
	s.Append(Message{Role: "user", Content: S("bonjour")})
	s.Append(Message{Role: "summary", Content: S("resume interne")})
	s.Append(Message{Role: "assistant", Content: S("salut")})
	api := s.AsAPI()
	if len(api) != 2 {
		t.Fatalf("resume non exclu : %d messages", len(api))
	}
}

func TestLastUserMessage(t *testing.T) {
	s := New()
	s.Append(Message{Role: "user", Content: S("premier")})
	s.Append(Message{Role: "assistant", Content: S("reponse")})
	s.Append(Message{Role: "user", Content: S("second")})
	if s.LastUserMessage() != "second" {
		t.Fatalf("dernier message user inattendu : %q", s.LastUserMessage())
	}
}

func TestTokenEstimate(t *testing.T) {
	s := New()
	s.Append(Message{Role: "user", Content: S(strings.Repeat("a", 400))}) // 100 tokens
	s.Append(Message{Role: "assistant", ToolCalls: []ToolCallMsg{{ID: "1", Type: "function", Function: FnSpec{Name: "x", Arguments: "{}"}}}})
	if s.TokenEstimate() != 164 {
		t.Fatalf("estimation inattendue : %d", s.TokenEstimate())
	}
}

func TestSaveLoadList(t *testing.T) {
	dir := t.TempDir()
	s := New()
	s.Title = "test session"
	s.Provider = "zai"
	s.Model = "glm-4.7"
	s.Append(Message{Role: "user", Content: S("q")})
	s.Append(Message{Role: "assistant", Content: S("r")})
	if _, err := s.Save(dir); err != nil {
		t.Fatal(err)
	}
	loaded := Load(s.ID, dir)
	if loaded == nil || loaded.Title != "test session" || len(loaded.Messages) != 2 {
		t.Fatalf("session mal rechargee : %+v", loaded)
	}
	list := List(dir)
	if len(list) != 1 || list[0].Title != "test session" || list[0].Messages != 2 {
		t.Fatalf("liste inattendue : %+v", list)
	}
	if List(t.TempDir()) == nil && len(List(t.TempDir())) != 0 {
		t.Fatal("repertoire vide doit donner liste vide")
	}
}

func TestLoadIntrouvable(t *testing.T) {
	if Load("absent", t.TempDir()) != nil {
		t.Fatal("session inexistante chargee")
	}
}

func TestCompactContext(t *testing.T) {
	s := New()
	for i := 0; i < 100; i++ {
		s.Append(Message{Role: "user", Content: S("message")})
	}
	s.Append(Message{Role: "assistant", Content: S("recent")})
	if s.CompactContext(20) == nil {
		t.Fatal("compaction non declenchee")
	}
	if len(s.Messages) != 21 { // 1 resume + 20 recents
		t.Fatalf("taille apres compaction : %d", len(s.Messages))
	}
	if s.Messages[0].Role != "summary" {
		t.Fatalf("resume absent : %s", s.Messages[0].Role)
	}
	if !strings.Contains(*s.Messages[0].Content, "resume de contexte") {
		t.Fatalf("contenu du resume inattendu : %q", *s.Messages[0].Content)
	}
	// sous le seuil : rien a compacter
	s2 := New()
	for i := 0; i < 10; i++ {
		s2.Append(Message{Role: "user", Content: S("m")})
	}
	if s2.CompactContext(20) != nil {
		t.Fatal("compaction inutile declenchee")
	}
}

func TestBuildSummary(t *testing.T) {
	old := []Message{
		{Role: "user", Content: S("corrige le bug de connexion")},
		{Role: "assistant", ToolCalls: []ToolCallMsg{
			{Function: FnSpec{Name: "read_file", Arguments: "{}"}},
			{Function: FnSpec{Name: "search_in_files", Arguments: "{}"}},
			{Function: FnSpec{Name: "read_file", Arguments: "{}"}},
		}},
		{Role: "tool", Content: S("erreur : fichier introuvable")},
	}
	summary := buildSummary(old)
	for _, want := range []string{
		"1 messages utilisateur anterieurs",
		"corrige le bug de connexion",
		"outil en erreur",
		"read_file (2)",
		"search_in_files (1)",
	} {
		if !strings.Contains(summary, want) {
			t.Fatalf("attendu %q dans le resume :\n%s", want, summary)
		}
	}
}
