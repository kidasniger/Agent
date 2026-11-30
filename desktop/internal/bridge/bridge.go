// Package bridge : serveur HTTP local embarque qui fait le pont entre
// l'UI (page HTML chargee dans la fenetre) et le noyau Go de l'agent.
//
// Endpoints :
//   GET  /            page de l'application (ui/index.html embarque)
//   POST /send        {text}  : question utilisateur -> tour d'agent
//   GET  /events      SSE : evenements du tour en cours
//   POST /confirm     {id, accept, auto_rest} : decision sur une proposition
//   POST /cancel      interruption du tour en cours
//   GET  /state       etat courant (session, todos, modeles, modes)
//   GET  /sessions    liste des sessions enregistrees
//   POST /resume     {id} : reprise d'une session
//   POST /new         nouvelle session
//   POST /config      {cles} : mise a jour de la configuration
//   POST /model       {model} : changement de modele en cours de session
//   GET  /tools       schemas des outils exposes au modele
//   GET  /log         journal des executions d'outils
package bridge

import (
	"context"
	"encoding/json"
	"fmt"
	"net"
	"net/http"
	"strings"
	"sync"
	"time"

	"zagent/desktop/internal/agent"
	"zagent/desktop/internal/config"
	"zagent/desktop/internal/session"
	"zagent/desktop/internal/tools"
	"zagent/desktop/internal/ui"
)

// State : etat serialisable de l'application.
type State struct {
	SessionID     string           `json:"session_id"`
	Title         string           `json:"title"`
	Root          string           `json:"root"`
	Provider      string           `json:"provider"`
	Model         string           `json:"model"`
	Models        []config.Model   `json:"models"`
	Providers     []string         `json:"providers"`
	ReadMode      string           `json:"read_mode"`
	WriteMode     string           `json:"write_mode"`
	ShellMode     string           `json:"shell_mode"`
	Todos         []map[string]any `json:"todos"`
	Running       bool             `json:"running"`
	MessageCount  int              `json:"message_count"`
	TokenEstimate int              `json:"token_estimate"`
	Version       string           `json:"version"`
}

// Server : serveur de pont de l'application.
type Server struct {
	mu      sync.Mutex
	agent   *agent.Agent
	version string

	// tour en cours
	cancel   context.CancelFunc
	running  bool
	autoRest bool

	// confirmations en attente
	confirmSeq int
	confirm    *confirmWait

	// clients SSE multiplexes
	sseClients map[chan agent.Ev]bool
}

// confirmWait : une demande de confirmation en attente de decision.
type confirmWait struct {
	id      int
	kind    string // create | edit | delete | command
	title   string
	path    string
	summary string
	diff    string
	ch      chan ConfirmAnswer
}

// ConfirmAnswer : decision de l'utilisateur sur une proposition.
type ConfirmAnswer struct {
	Accept   bool `json:"accept"`
	AutoRest bool `json:"auto_rest"` // "cette fois seulement" pour le reste du tour
}

// New : construit le serveur et branche le handler de confirmation.
func New(a *agent.Agent, version string) *Server {
	s := &Server{
		agent:      a,
		version:    version,
		sseClients: map[chan agent.Ev]bool{},
	}
	a.Ctx.ConfirmHandler = s.confirmHandler
	return s
}

// Start : demarre l'ecoute sur 127.0.0.1 (port aleatoire).
// Retourne l'URL de l'application.
func (s *Server) Start() (string, error) {
	mux := http.NewServeMux()
	mux.HandleFunc("GET /", s.handleIndex)
	mux.HandleFunc("POST /send", s.handleSend)
	mux.HandleFunc("GET /events", s.handleEvents)
	mux.HandleFunc("POST /confirm", s.handleConfirm)
	mux.HandleFunc("POST /cancel", s.handleCancel)
	mux.HandleFunc("GET /state", s.handleState)
	mux.HandleFunc("GET /sessions", s.handleSessions)
	mux.HandleFunc("POST /resume", s.handleResume)
	mux.HandleFunc("POST /new", s.handleNew)
	mux.HandleFunc("POST /config", s.handleConfig)
	mux.HandleFunc("POST /model", s.handleModel)
	mux.HandleFunc("GET /tools", s.handleTools)
	mux.HandleFunc("GET /log", s.handleLog)

	listener, err := net.Listen("tcp", "127.0.0.1:0")
	if err != nil {
		return "", err
	}
	srv := &http.Server{Handler: mux, ReadHeaderTimeout: 5 * time.Second}
	go srv.Serve(listener)
	return fmt.Sprintf("http://127.0.0.1:%d/", listener.Addr().(*net.TCPAddr).Port), nil
}

// ---- emission SSE ----

func (s *Server) broadcast(ev agent.Ev) {
	s.mu.Lock()
	for ch := range s.sseClients {
		select {
		case ch <- ev:
		default: // client lent : on ne bloque pas l'agent
		}
	}
	s.mu.Unlock()
}

// ---- confirmation ----

// confirmHandler : appel d'outil sensible : emet la proposition vers l'UI
// (evenements confirm_request + confirm_detail) puis attend la decision
// (timeout 5 min, annulation possible).
func (s *Server) confirmHandler(p tools.Proposition) bool {
	s.mu.Lock()
	// auto-accept actif pour le reste du tour
	if s.autoRest {
		s.mu.Unlock()
		return true
	}
	s.confirmSeq++
	id := s.confirmSeq
	s.mu.Unlock()

	rel := p.Path
	if p.Kind == "command" {
		rel = p.Summary // la commande s'affiche en detail
	}
	_ = rel
	// calcul du diff pour l'affichage (identique a confirm_proposition)
	diffText := ""
	switch {
	case p.OldContent == nil && p.NewContent == nil:
		diffText = "(sans changement de contenu)"
	case p.OldContent != nil && p.NewContent != nil:
		d := tools.UnifiedDiff(*p.OldContent, *p.NewContent, p.Path)
		if d == "" {
			diffText = "(aucune difference de contenu)"
		} else {
			diffText = d
		}
	}
	title := map[string]string{
		"create":  "creation de fichier",
		"edit":    "modification",
		"delete":  "suppression",
		"command": "commande a confirmer",
	}[p.Kind]

	answer := make(chan ConfirmAnswer, 1)
	s.mu.Lock()
	s.confirm = &confirmWait{
		id: id, kind: p.Kind, title: title, path: p.Path,
		summary: p.Summary, diff: diffText, ch: answer,
	}
	s.mu.Unlock()

	// emission de la demande vers l'UI (donnees detaillees dans Text/Detail)
	s.broadcast(agent.Ev{
		Kind: "confirm_request", Name: p.Kind,
		Text: fmt.Sprintf(`{"id":%d,"title":%q,"path":%q,"summary":%q}`,
			id, title, p.Path, p.Summary),
		Detail: diffText,
	})

	timeout := time.NewTimer(5 * time.Minute)
	defer timeout.Stop()
	var cancelCh <-chan struct{}
	s.mu.Lock()
	if s.cancel != nil {
		cancelCh = nil // le contexte du tour est deja surveille par runTurn
	}
	s.mu.Unlock()
	_ = cancelCh

	select {
	case a := <-answer:
		if a.AutoRest {
			s.mu.Lock()
			s.autoRest = true
			s.mu.Unlock()
		}
		return a.Accept
	case <-timeout.C:
		return false
	}
}

// ---- handlers ----

func writeJSON(w http.ResponseWriter, code int, v any) {
	w.Header().Set("Content-Type", "application/json; charset=utf-8")
	w.WriteHeader(code)
	json.NewEncoder(w).Encode(v)
}

func readBody(r *http.Request, v any) error {
	defer r.Body.Close()
	dec := json.NewDecoder(r.Body)
	return dec.Decode(v)
}

func (s *Server) handleIndex(w http.ResponseWriter, r *http.Request) {
	w.Header().Set("Content-Type", "text/html; charset=utf-8")
	w.Write(ui.IndexHTML)
}

// handleSend : question utilisateur -> execution du tour dans une goroutine.
func (s *Server) handleSend(w http.ResponseWriter, r *http.Request) {
	var body struct{ Text string `json:"text"` }
	if err := readBody(r, &body); err != nil || strings.TrimSpace(body.Text) == "" {
		writeJSON(w, http.StatusBadRequest, map[string]string{"error": "texte requis"})
		return
	}
	s.mu.Lock()
	if s.running {
		s.mu.Unlock()
		writeJSON(w, http.StatusConflict, map[string]string{"error": "un tour est deja en cours"})
		return
	}
	s.running = true
	s.autoRest = false
	s.confirm = nil
	ctx, cancel := context.WithCancel(context.Background())
	s.cancel = cancel
	s.mu.Unlock()

	go func() {
		defer func() {
			s.mu.Lock()
			s.running = false
			s.cancel = nil
			s.mu.Unlock()
			cancel()
			s.broadcast(agent.Ev{Kind: "idle"})
		}()
		s.agent.RunTurn(ctx, body.Text, func(ev agent.Ev) {
			s.broadcast(ev)
		})
		// sauvegarde de session comme run_interactive (apres chaque tour)
		if _, err := s.agent.SaveSession(); err != nil {
			s.broadcast(agent.Ev{Kind: "error", Message: "sauvegarde impossible : " + err.Error()})
		}
	}()
	writeJSON(w, http.StatusOK, map[string]bool{"ok": true})
}

// handleEvents : flux SSE des evenements du tour.
func (s *Server) handleEvents(w http.ResponseWriter, r *http.Request) {
	flusher, ok := w.(http.Flusher)
	if !ok {
		http.Error(w, "streaming non supporte", http.StatusInternalServerError)
		return
	}
	w.Header().Set("Content-Type", "text/event-stream")
	w.Header().Set("Cache-Control", "no-cache")
	w.Header().Set("Connection", "keep-alive")

	ch := make(chan agent.Ev, 64)
	s.mu.Lock()
	s.sseClients[ch] = true
	s.mu.Unlock()
	defer func() {
		s.mu.Lock()
		delete(s.sseClients, ch)
		s.mu.Unlock()
	}()

	// etat initial : reprise d'un tour en cours impossible, on transmet l'etat
	snapshot := s.stateSnapshot()
	data, _ := json.Marshal(snapshot)
	fmt.Fprintf(w, "event: state\ndata: %s\n\n", data)
	flusher.Flush()

	for {
		select {
		case <-r.Context().Done():
			return
		case ev := <-ch:
			data, _ := json.Marshal(ev)
			fmt.Fprintf(w, "event: agent\ndata: %s\n\n", data)
			flusher.Flush()
		}
	}
}

// handleConfirm : decision de l'utilisateur sur une proposition.
func (s *Server) handleConfirm(w http.ResponseWriter, r *http.Request) {
	var body ConfirmAnswer
	if err := readBody(r, &body); err != nil {
		writeJSON(w, http.StatusBadRequest, map[string]string{"error": "corps illisible"})
		return
	}
	s.mu.Lock()
	c := s.confirm
	s.mu.Unlock()
	if c == nil {
		writeJSON(w, http.StatusConflict, map[string]string{"error": "aucune confirmation en attente"})
		return
	}
	select {
	case c.ch <- body:
	default:
	}
	s.mu.Lock()
	s.confirm = nil
	s.mu.Unlock()
	writeJSON(w, http.StatusOK, map[string]bool{"ok": true})
}

// pendingConfirmJSON : proposition en attente, pour l'UI.
func (s *Server) pendingConfirmJSON() any {
	s.mu.Lock()
	defer s.mu.Unlock()
	c := s.confirm
	if c == nil {
		return nil
	}
	return map[string]any{
		"id":      c.id,
		"kind":    c.kind,
		"title":   c.title,
		"path":    c.path,
		"summary": c.summary,
		"diff":    c.diff,
	}
}

// handleCancel : interruption du tour en cours.
func (s *Server) handleCancel(w http.ResponseWriter, r *http.Request) {
	s.mu.Lock()
	cancel := s.cancel
	running := s.running
	confirm := s.confirm
	s.confirm = nil
	s.mu.Unlock()
	if confirm != nil {
		select {
		case confirm.ch <- ConfirmAnswer{Accept: false}:
		default:
		}
	}
	if cancel != nil {
		cancel()
	}
	writeJSON(w, http.StatusOK, map[string]bool{"ok": true, "was_running": running})
}

// stateSnapshot : etat courant complet (sous verrou leger).
func (s *Server) stateSnapshot() State {
	s.mu.Lock()
	running := s.running
	s.mu.Unlock()
	a := s.agent
	todos := append([]map[string]any(nil), a.Ctx.Todos...)
	provs := make([]string, 0, len(config.Providers))
	for k := range config.Providers {
		provs = append(provs, k)
	}
	// tri alphabetique des fournisseurs
	for i := 0; i < len(provs); i++ {
		for j := i + 1; j < len(provs); j++ {
			if provs[j] < provs[i] {
				provs[i], provs[j] = provs[j], provs[i]
			}
		}
	}
	return State{
		SessionID:     a.Session.ID,
		Title:          a.Session.Title,
		Root:           a.Root,
		Provider:       a.Config.Provider,
		Model:          a.Session.Model,
		Models:         a.Config.ModelList(),
		Providers:      provs,
		ReadMode:       a.Config.ReadMode,
		WriteMode:      a.Config.WriteMode,
		ShellMode:      a.Config.ShellMode,
		Todos:          todos,
		Running:        running,
		MessageCount:   len(a.Session.Messages),
		TokenEstimate:  a.Session.TokenEstimate(),
		Version:        s.version,
	}
}

// handleState : etat courant pour l'UI.
func (s *Server) handleState(w http.ResponseWriter, r *http.Request) {
	state := s.stateSnapshot()
	stateJSON, _ := json.Marshal(state)
	extra := map[string]any{
		"pending_confirm": s.pendingConfirmJSON(),
	}
	writeJSON(w, http.StatusOK, map[string]any{
		"state": json.RawMessage(stateJSON),
		"extra": extra,
	})
}

// handleSessions : liste des sessions enregistrees.
func (s *Server) handleSessions(w http.ResponseWriter, r *http.Request) {
	writeJSON(w, http.StatusOK, session.List(s.agent.Config.HistoryRoot()))
}

// handleResume : reprise d'une session enregistree.
func (s *Server) handleResume(w http.ResponseWriter, r *http.Request) {
	var body struct{ ID string `json:"id"` }
	if err := readBody(r, &body); err != nil || body.ID == "" {
		writeJSON(w, http.StatusBadRequest, map[string]string{"error": "id requis"})
		return
	}
	s.mu.Lock()
	if s.running {
		s.mu.Unlock()
		writeJSON(w, http.StatusConflict, map[string]string{"error": "un tour est deja en cours"})
		return
	}
	s.mu.Unlock()
	sess := session.Load(body.ID, s.agent.Config.HistoryRoot())
	if sess == nil {
		writeJSON(w, http.StatusNotFound, map[string]string{"error": "session introuvable : " + body.ID})
		return
	}
	// transcription des messages pour l'affichage de l'historique
	type view struct {
		Role    string `json:"role"`
		Content string `json:"content"`
	}
	var history []view
	for _, m := range sess.Messages {
		if m.Role == "summary" {
			history = append(history, view{"resume", *m.Content})
			continue
		}
		switch {
		case m.Role == "user":
			history = append(history, view{"user", deref(m.Content)})
		case m.Role == "assistant" && m.Content != nil:
			history = append(history, view{"agent", deref(m.Content)})
		case m.Role == "assistant":
			names := []string{}
			for _, tc := range m.ToolCalls {
				names = append(names, tc.Function.Name)
			}
			history = append(history, view{"outil", "appels : " + strings.Join(names, ", ")})
		case m.Role == "tool":
			history = append(history, view{"resultat", deref(m.Content)})
		}
	}
	writeJSON(w, http.StatusOK, map[string]any{
		"session": map[string]any{
			"id": sess.ID, "title": sess.Title, "model": sess.Model,
			"provider": sess.Provider, "messages": len(sess.Messages),
		},
		"history": history,
	})
}

func deref(p *string) string {
	if p == nil {
		return ""
	}
	return *p
}

// handleNew : nouvelle session vierge (l'ancienne est sauvegardee).
func (s *Server) handleNew(w http.ResponseWriter, r *http.Request) {
	s.mu.Lock()
	running := s.running
	s.mu.Unlock()
	if running {
		writeJSON(w, http.StatusConflict, map[string]string{"error": "un tour est deja en cours"})
		return
	}
	if _, err := s.agent.SaveSession(); err != nil {
		// pas bloquant : on continue avec la nouvelle session
		_ = err
	}
	s.agent.ResetSession()
	writeJSON(w, http.StatusOK, map[string]bool{"ok": true})
}

// handleConfig : mise a jour de la configuration.
func (s *Server) handleConfig(w http.ResponseWriter, r *http.Request) {
	var body map[string]any
	if err := readBody(r, &body); err != nil {
		writeJSON(w, http.StatusBadRequest, map[string]string{"error": "corps illisible"})
		return
	}
	cfg := s.agent.Config
	if v, ok := body["provider"].(string); ok && v != "" {
		if _, known := config.Providers[v]; !known {
			writeJSON(w, http.StatusBadRequest, map[string]string{"error": "fournisseur inconnu : " + v})
			return
		}
		cfg.Provider = v
		if !modelInList(cfg) {
			cfg.Model = config.Providers[v].DefaultModel
		}
	}
	if v, ok := body["model"].(string); ok && v != "" {
		cfg.Model = v
	}
	if v, ok := body["temperature"].(float64); ok {
		cfg.Temperature = v
	}
	if v, ok := body["max_hops"].(float64); ok {
		cfg.MaxHops = int(v)
	}
	for key, dst := range map[string]*string{
		"read_mode":  &cfg.ReadMode,
		"write_mode": &cfg.WriteMode,
		"shell_mode": &cfg.ShellMode,
	} {
		if v, ok := body[key].(string); ok {
			if v != "auto" && v != "confirm" && v != "deny" {
				writeJSON(w, http.StatusBadRequest, map[string]string{"error": "mode inconnu : " + v})
				return
			}
			*dst = v
		}
	}
	if v, ok := body["api_key"].(string); ok && v != "" {
		// cle API : stockee dans le fichier de cles local, jamais config.json
		if err := config.SaveKey(cfg.Provider, v); err != nil {
			writeJSON(w, http.StatusInternalServerError, map[string]string{"error": err.Error()})
			return
		}
		cfg.Keys[cfg.Provider] = v
	}
	if err := config.Save(cfg); err != nil {
		writeJSON(w, http.StatusInternalServerError, map[string]string{"error": err.Error()})
		return
	}
	s.agent.ApplyConfig(cfg)
	writeJSON(w, http.StatusOK, map[string]bool{"ok": true})
}

func modelInList(cfg config.Config) bool {
	for _, m := range config.Providers[cfg.Provider].Models {
		if m.ID == cfg.Model {
			return true
		}
	}
	return false
}

// handleModel : changement de modele en cours de session.
func (s *Server) handleModel(w http.ResponseWriter, r *http.Request) {
	var body struct{ Model string `json:"model"` }
	if err := readBody(r, &body); err != nil || body.Model == "" {
		writeJSON(w, http.StatusBadRequest, map[string]string{"error": "modele requis"})
		return
	}
	s.agent.SwitchModel(body.Model)
	writeJSON(w, http.StatusOK, map[string]bool{"ok": true})
}

// handleTools : schemas des outils exposes au modele.
func (s *Server) handleTools(w http.ResponseWriter, r *http.Request) {
	writeJSON(w, http.StatusOK, s.agent.Toolbox.Schemas())
}

// handleLog : journal des executions d'outils (avec detail par outil).
func (s *Server) handleLog(w http.ResponseWriter, r *http.Request) {
	writeJSON(w, http.StatusOK, s.agent.Toolbox.Executed())
}
