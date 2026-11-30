// Tests : agent - tour complet avec mock, evenements, session, compaction
// (fidele aux tests Python test_e2e.py).
package agent

import (
	"context"
	"strings"
	"sync"
	"testing"

	"zagent/desktop/internal/config"
	"zagent/desktop/internal/mock"
	"zagent/desktop/internal/session"
	"zagent/desktop/internal/tools"
)

func newTestAgent(t *testing.T, writeMode string) (*Agent, []Ev) {
	t.Helper()
	root := t.TempDir()
	cfg := config.Default()
	cfg.WriteMode = writeMode
	cfg.ShellMode = writeMode
	cfg.HistoryDir = t.TempDir() // sessions isolees des tests
	a := New(cfg, root, nil, "")
	a.SetClient(mock.NewChatter())
	// confirmations acceptees automatiquement en mode auto
	if writeMode == "auto" {
		a.Ctx.ConfirmHandler = func(tools.Proposition) bool { return true }
	}
	return a, nil
}

// collectEvenements : lance un tour et recueille les evenements.
func runTurnCollect(t *testing.T, a *Agent, input string) []Ev {
	t.Helper()
	var mu sync.Mutex
	var evs []Ev
	a.RunTurn(context.Background(), input, func(ev Ev) {
		mu.Lock()
		evs = append(evs, ev)
		mu.Unlock()
	})
	return evs
}

func kinds(evs []Ev) []string {
	out := make([]string, len(evs))
	for i, e := range evs {
		out[i] = e.Kind
	}
	return out
}

func TestRunTurnAvecOutilsEtReponse(t *testing.T) {
	a, _ := newTestAgent(t, "auto")
	evs := runTurnCollect(t, a, "inventorie le projet")
	k := kinds(evs)
	// scenario du mock : list_dir puis update_todos puis reponse finale
	var toolNames []string
	hasToolDone := false
	hasDelta := false
	hasTurnEnd := false
	var lastStats *TurnStats
	for _, e := range evs {
		switch e.Kind {
		case "tool_start":
			toolNames = append(toolNames, e.Name)
		case "tool_done":
			hasToolDone = true
		case "delta":
			hasDelta = true
		case "turn_end":
			hasTurnEnd = true
			lastStats = e.Stats
		}
	}
	_ = k
	if len(toolNames) != 2 || toolNames[0] != "list_dir" || toolNames[1] != "update_todos" {
		t.Fatalf("outils inattendus : %v", toolNames)
	}
	if !hasToolDone || !hasTurnEnd {
		t.Fatalf("evenements manquants : %v", kinds(evs))
	}
	_ = hasDelta
	if lastStats == nil || lastStats.Tools != 2 || lastStats.Hops < 3 {
		t.Fatalf("stats inattendues : %+v", lastStats)
	}
	if lastStats.TokensIn == 0 || lastStats.TokensOut == 0 {
		t.Fatalf("tokens non comptes : %+v", lastStats)
	}
}

func TestRunTurnTexteFinal(t *testing.T) {
	a, _ := newTestAgent(t, "auto")
	// chaque tour : list_dir + update_todos + reponse finale
	runTurnCollect(t, a, "q1")
	runTurnCollect(t, a, "q2")
	evs := runTurnCollect(t, a, "q3")
	var text string
	for _, e := range evs {
		if e.Kind == "delta" {
			text += e.Text
		}
	}
	if !strings.Contains(text, "structure detectee") {
		t.Fatalf("texte final inattendu : %q", text)
	}
	// session par tour : 1 user, 2 assistant (tool_calls), 2 tool, 1 final
	roles := map[string]int{}
	for _, m := range a.Session.Messages {
		roles[m.Role]++
	}
	if roles["user"] != 3 {
		t.Fatalf("messages user inattendus : %v", roles)
	}
	if roles["tool"] != 6 {
		t.Fatalf("messages tool inattendus : %v", roles)
	}
	if roles["assistant"] != 9 {
		t.Fatalf("messages assistant inattendus : %v", roles)
	}
}

func TestSessionTitreEtSauvegarde(t *testing.T) {
	a, _ := newTestAgent(t, "auto")
	runTurnCollect(t, a, "corrige le bug dans la fonction xyz")
	if a.Session.Title != "corrige le bug dans la fonction xyz" {
		t.Fatalf("titre inattendu : %q", a.Session.Title)
	}
	path, err := a.SaveSession()
	if err != nil {
		t.Fatal(err)
	}
	if !strings.HasSuffix(path, a.Session.ID+".json") {
		t.Fatalf("chemin de session inattendu : %s", path)
	}
	// la session est relisible
	loaded := session.Load(a.Session.ID, a.Config.HistoryRoot())
	if loaded == nil || len(loaded.Messages) == 0 {
		t.Fatal("session non relisible")
	}
}

func TestSwitchModel(t *testing.T) {
	a, _ := newTestAgent(t, "auto")
	a.SwitchModel("glm-4.7-flash")
	if a.Session.Model != "glm-4.7-flash" {
		t.Fatalf("modele non change : %s", a.Session.Model)
	}
}

func TestSansCleAPI(t *testing.T) {
	root := t.TempDir()
	cfg := config.Default()
	cfg.Keys = map[string]string{}
	a := New(cfg, root, nil, "")
	// pas de client mock ni de cle : erreur remontee
	evs := runTurnCollect(t, a, "bonjour")
	found := false
	for _, e := range evs {
		if e.Kind == "error" && strings.Contains(e.Message, "cle API") {
			found = true
		}
	}
	if !found {
		t.Fatalf("erreur de cle absente : %v", kinds(evs))
	}
}

func TestTokenEstimate(t *testing.T) {
	a, _ := newTestAgent(t, "auto")
	runTurnCollect(t, a, "q1")
	if a.Session.TokenEstimate() == 0 {
		t.Fatal("estimation de tokens nulle apres un tour")
	}
}

func TestCompactionContexte(t *testing.T) {
	// une session longue se compacte au-dela de 80 messages
	root := t.TempDir()
	cfg := config.Default()
	cfg.HistoryDir = t.TempDir()
	a := New(cfg, root, nil, "")
	// 60 messages, puis un tour de 25 messages : compaction
	for i := 0; i < 60; i++ {
		a.Session.Append(session.Message{Role: "user", Content: session.S("msg")})
	}
	// injection directe de messages pour depasser le seuil
	for i := 0; i < 25; i++ {
		a.Session.Append(session.Message{Role: "assistant", Content: session.S("rep")})
	}
	a.Session.CompactContext(20)
	if len(a.Session.Messages) > 21 { // 1 resume + 20 recents
		t.Fatalf("compaction ineffective : %d messages", len(a.Session.Messages))
	}
	if a.Session.Messages[0].Role != "summary" {
		t.Fatalf("premier message apres compaction : %s", a.Session.Messages[0].Role)
	}
	// le summary n'est pas envoye au fournisseur
	if len(a.Session.AsAPI()) != 20 {
		t.Fatalf("resume inclus dans l'API : %d messages", len(a.Session.AsAPI()))
	}
}
