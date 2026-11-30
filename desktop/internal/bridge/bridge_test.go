// Tests : bridge HTTP - UI servie, tour complet via /send, evenements SSE,
// confirmation, annulation, sessions, configuration.
package bridge

import (
	"encoding/json"
	"fmt"
	"io"
	"net/http"
	"strings"
	"sync"
	"testing"
	"time"

	"zagent/desktop/internal/agent"
	"zagent/desktop/internal/config"
	"zagent/desktop/internal/mock"
	"zagent/desktop/internal/tools"
)

// testApp : serveur lance sur un projet temporaire avec mock.
type testApp struct {
	srv   *Server
	base  string
	a     *agent.Agent
}

func newApp(t *testing.T, writeMode string) *testApp {
	t.Helper()
	root := t.TempDir()
	cfg := config.Default()
	cfg.WriteMode = writeMode
	cfg.ShellMode = writeMode
	cfg.HistoryDir = t.TempDir()
	a := agent.New(cfg, root, nil, "")
	a.SetClient(mock.NewChatter())
	srv := New(a, "test")
	url, err := srv.Start()
	if err != nil {
		t.Fatal(err)
	}
	t.Cleanup(func() {})
	return &testApp{srv: srv, base: strings.TrimRight(url, "/"), a: a}
}

func (app *testApp) post(path string, body any) (*http.Response, string) {
	var reader io.Reader
	if body != nil {
		data, _ := json.Marshal(body)
		reader = strings.NewReader(string(data))
	}
	resp, err := http.Post(app.base+path, "application/json", reader)
	if err != nil {
		return nil, ""
	}
	content, _ := io.ReadAll(resp.Body)
	resp.Body.Close()
	return resp, string(content)
}

func (app *testApp) get(path string) (*http.Response, string) {
	resp, err := http.Get(app.base + path)
	if err != nil {
		return nil, ""
	}
	content, _ := io.ReadAll(resp.Body)
	resp.Body.Close()
	return resp, string(content)
}

func TestPageUIServie(t *testing.T) {
	app := newApp(t, "auto")
	resp, body := app.get("/")
	if resp == nil || resp.StatusCode != http.StatusOK {
		t.Fatal("page non servie")
	}
	for _, want := range []string{"ZAgent", "discussion", "sessions", "outils",
		"journal", "parametres", "a propos", "vous >", "zagent >", "commandes locales"} {
		if !strings.Contains(body, want) {
			t.Fatalf("element absent de l'UI : %q", want)
		}
	}
	if strings.ContainsAny(body, "\U0001F300\uE000") { // pas d'emojis ni zone privee
		t.Fatal("caracteres decoratifs interdits presents")
	}
}

func TestStateEtTools(t *testing.T) {
	app := newApp(t, "auto")
	resp, body := app.get("/state")
	if resp == nil || resp.StatusCode != http.StatusOK {
		t.Fatal("state inaccessible")
	}
	var state struct {
		State struct {
			Provider   string `json:"provider"`
			Model      string `json:"model"`
			Version    string `json:"version"`
			Providers  []string `json:"providers"`
			Todos      []map[string]any `json:"todos"`
		} `json:"state"`
	}
	json.Unmarshal([]byte(body), &state)
	if state.State.Provider != "zai" || state.State.Model != "glm-4.7" {
		t.Fatalf("etat inattendu : %+v", state.State)
	}
	if state.State.Version != "test" {
		t.Fatalf("version absente : %+v", state.State)
	}
	resp, body = app.get("/tools")
	if resp == nil || !strings.Contains(body, "read_file") {
		t.Fatal("schemas d'outils inaccessibles")
	}
}

// ecouterSSE : ouvre le flux SSE et collecte les evenements jusqu'a arret.
func ecouterSSE(t *testing.T, app *testApp) (<-chan map[string]any, func()) {
	resp, err := http.Get(app.base + "/events")
	if err != nil {
		t.Fatal(err)
	}
	events := make(chan map[string]any, 32)
	go func() {
		defer resp.Body.Close()
		data := make([]byte, 4096)
		var buf []byte
		for {
			n, err := resp.Body.Read(data)
			if n > 0 {
				buf = append(buf, data[:n]...)
				// extraction des lignes "event: agent" + "data: {...}"
				for {
					i := indexOfEvent(buf)
					if i < 0 {
						break
					}
					payload := extractJSON(string(buf[i:]))
					if payload != "" {
						var ev map[string]any
						if json.Unmarshal([]byte(payload), &ev) == nil {
							select {
							case events <- ev:
							default:
							}
						}
					}
					buf = buf[i+len(payload):]
					// sauter le reste de l'enregistrement
					if j := strings.Index(string(buf), "\n\n"); j >= 0 {
						buf = buf[j+2:]
					} else {
						buf = nil
					}
				}
			}
			if err != nil {
				close(events)
				return
			}
		}
	}()
	stop := func() {
		resp.Body.Close()
	}
	return events, stop
}

func indexOfEvent(buf []byte) int {
	return strings.Index(string(buf), "data: ")
}

func extractJSON(s string) string {
	i := strings.Index(s, "data: ")
	if i < 0 {
		return ""
	}
	rest := s[i+6:]
	j := strings.Index(rest, "\n")
	if j < 0 {
		j = len(rest)
	}
	return rest[:j]
}

func TestTourCompletAvecOutils(t *testing.T) {
	app := newApp(t, "auto")
	evs, stop := ecouterSSE(t, app)
	defer stop()

	resp, _ := app.post("/send", map[string]string{"text": "inventorie le projet"})
	if resp == nil || resp.StatusCode != http.StatusOK {
		t.Fatal("envoi refuse")
	}

	var gotDelta, gotToolDone, gotTurnEnd bool
	var toolNames []string
	deadline := time.After(8 * time.Second)
collect:
	for {
		select {
		case <-deadline:
			t.Fatalf("tour incomplet : delta=%v tool=%v end=%v", gotDelta, toolNames, gotTurnEnd)
		case ev, ok := <-evs:
			if !ok {
				break collect
			}
			switch ev["kind"] {
			case "delta":
				gotDelta = true
			case "tool_start":
				toolNames = append(toolNames, fmt.Sprint(ev["name"]))
			case "tool_done":
				gotToolDone = true
			case "turn_end":
				gotTurnEnd = true
				break collect
			}
		}
	}
	if !gotDelta || !gotToolDone || !gotTurnEnd {
		t.Fatalf("evenements manquants : delta=%v done=%v end=%v", gotDelta, gotToolDone, gotTurnEnd)
	}
	if len(toolNames) != 2 || toolNames[0] != "list_dir" || toolNames[1] != "update_todos" {
		t.Fatalf("outils inattendus : %v", toolNames)
	}
	// la session est sauvegardee apres le tour
	resp2, body := app.get("/sessions")
	if resp2 == nil || !strings.Contains(body, "inventorie le projet") {
		t.Fatalf("session non sauvegardee : %s", body)
	}
}

func TestConfirmationRefusee(t *testing.T) {
	// mock dont le scenario declenche une ecriture :
	// le mock standard n'appelle pas write_file ; on l'invoque directement
	// a travers un tour custom via ConfirmHandler du serveur.
	root := t.TempDir()
	cfg := config.Default()
	cfg.WriteMode = "confirm"
	cfg.HistoryDir = t.TempDir()
	a := agent.New(cfg, root, nil, "")
	a.SetClient(mock.NewChatter())
	srv := New(a, "test")
	url, err := srv.Start()
	if err != nil {
		t.Fatal(err)
	}
	app := &testApp{srv: srv, base: strings.TrimRight(url, "/"), a: a}

	// declenche une proposition en mode confirm : passe par ConfirmHandler
	// (le mock ne fait pas d'ecriture, on teste le handler directement)
	prop := tools.Proposition{
		Path:       root + "/x.txt",
		NewContent: strPtr("contenu"),
		OldContent: strPtr(""),
		Kind:       "create",
		Summary:    "ecriture de x.txt",
	}
	evs, stop := ecouterSSE(t, app)
	defer stop()

	// appel direct du handler de confirmation du serveur dans une goroutine
	answer := make(chan bool, 1)
	go func() {
		answer <- srv.agent.Ctx.ConfirmHandler(prop)
	}()
	// l'UI recoit confirm_request : on lit l'evenement
	deadline := time.After(3 * time.Second)
	var request map[string]any
selectloop:
	for {
		select {
		case <-deadline:
			t.Fatal("confirm_request non emis")
		case ev, ok := <-evs:
			if !ok {
				break selectloop
			}
			if ev["kind"] == "confirm_request" {
				request = ev
				break selectloop
			}
		}
	}
	if request == nil {
		t.Fatal("aucune demande de confirmation recue")
	}
	if request["name"] != "create" {
		t.Fatalf("type de proposition inattendu : %v", request["name"])
	}
	// decision via /confirm : refus
	resp, body := app.post("/confirm", map[string]any{"accept": false})
	if resp == nil || resp.StatusCode != http.StatusOK {
		t.Fatalf("refus non accepte : %s", body)
	}
	if <-answer != false {
		t.Fatal("refus non transmis au handler")
	}
}

func TestNouvelleSessionEtResume(t *testing.T) {
	app := newApp(t, "auto")
	// tour initial : cree la session sauvegardee
	app.post("/send", map[string]string{"text": "premiere demande"})
	time.Sleep(300 * time.Millisecond)
	_, body := app.get("/sessions")
	var list []map[string]any
	json.Unmarshal([]byte(body), &list)
	if len(list) != 1 {
		t.Fatalf("sessions inattendues : %s", body)
	}
	id := fmt.Sprint(list[0]["id"])

	// nouvelle session
	resp, _ := app.post("/new", nil)
	if resp == nil || resp.StatusCode != http.StatusOK {
		t.Fatal("nouvelle session refusee")
	}
	if app.a.Session.ID == id {
		t.Fatal("session non renouvelee")
	}

	// reprise de l'ancienne
	resp, body = app.post("/resume", map[string]string{"id": id})
	if resp == nil || resp.StatusCode != http.StatusOK {
		t.Fatalf("reprise refusee : %s", body)
	}
	var data struct {
		Session struct{ ID string `json:"id"` } `json:"session"`
		History []struct{ Role string `json:"role"` } `json:"history"`
	}
	json.Unmarshal([]byte(body), &data)
	if data.Session.ID != id {
		t.Fatalf("session reprise erronee : %s", body)
	}
	// reprise d'une session inexistante
	resp, _ = app.post("/resume", map[string]string{"id": "inconnu"})
	if resp == nil || resp.StatusCode != http.StatusNotFound {
		t.Fatal("session inexistante acceptee")
	}
}

func TestConfigMiseAJour(t *testing.T) {
	app := newApp(t, "auto")
	// configuration invalide refusee
	resp, _ := app.post("/config", map[string]any{"model": "x", "write_mode": "nimportequoi"})
	if resp == nil || resp.StatusCode != http.StatusBadRequest {
		t.Fatalf("mode invalide accepte : %d", resp.StatusCode)
	}
	// fournisseur inconnu refuse
	resp, _ = app.post("/config", map[string]any{"provider": "inconnu"})
	if resp == nil || resp.StatusCode != http.StatusBadRequest {
		t.Fatal("fournisseur inconnu accepte")
	}
	// mise a jour valide
	resp, _ = app.post("/config", map[string]any{"model": "glm-4.7-flash", "write_mode": "auto"})
	if resp == nil || resp.StatusCode != http.StatusOK {
		t.Fatal("mise a jour refusee")
	}
	if app.a.Config.Model != "glm-4.7-flash" || app.a.Policy.Mode("write") != "auto" {
		t.Fatalf("configuration non appliquee : %+v", app.a.Config)
	}
}

func TestChangementModele(t *testing.T) {
	app := newApp(t, "auto")
	resp, _ := app.post("/model", map[string]string{"model": "glm-4.7-flash"})
	if resp == nil || resp.StatusCode != http.StatusOK {
		t.Fatal("changement de modele refuse")
	}
	if app.a.Session.Model != "glm-4.7-flash" {
		t.Fatalf("modele non change : %s", app.a.Session.Model)
	}
}

func TestJournalOutils(t *testing.T) {
	app := newApp(t, "auto")
	app.post("/send", map[string]string{"text": "q"})
	time.Sleep(400 * time.Millisecond)
	resp, body := app.get("/log")
	if resp == nil || !strings.Contains(body, "list_dir") {
		t.Fatalf("journal vide : %s", body)
	}
}

func TestEnvoiVideRefuse(t *testing.T) {
	app := newApp(t, "auto")
	resp, _ := app.post("/send", map[string]string{"text": "   "})
	if resp == nil || resp.StatusCode != http.StatusBadRequest {
		t.Fatal("texte vide accepte")
	}
	resp2, _ := app.post("/send", nil)
	if resp2 == nil || resp2.StatusCode != http.StatusBadRequest {
		t.Fatal("corps vide accepte")
	}
}

func TestDeuxToursConsecutifs(t *testing.T) {
	app := newApp(t, "auto")
	evs, stop := ecouterSSE(t, app)
	defer stop()
	app.post("/send", map[string]string{"text": "tour un"})
	var done bool
	deadline := time.After(6 * time.Second)
	for !done {
		select {
		case <-deadline:
			t.Fatal("premier tour sans fin")
		case ev, ok := <-evs:
			if !ok {
				t.Fatal("flux coupe")
			}
			if ev["kind"] == "turn_end" || ev["kind"] == "idle" {
				done = true
			}
		}
	}
	// deuxieme tour pendant que le premier est fini
	resp, _ := app.post("/send", map[string]string{"text": "tour deux"})
	if resp == nil || resp.StatusCode != http.StatusOK {
		t.Fatal("second tour refuse")
	}
}

func strPtr(s string) *string { return &s }

var _ = sync.Mutex{}
