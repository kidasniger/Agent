// Package session : historique persiste, reprise de conversation,
// gestion du contexte (fidele a zagent/core/session.py).
package session

import (
	"crypto/rand"
	"encoding/hex"
	"encoding/json"
	"fmt"
	"os"
	"path/filepath"
	"sort"
	"strings"
	"time"
)

// MaxContextMessages : au-dela, les plus anciens sont compactes.
const MaxContextMessages = 80

// Message : un message de conversation au format API
// (role/content/tool_calls). Content nil = tool_calls attendus.
type Message struct {
	Role       string         `json:"role"`
	Content    *string       `json:"content"`
	ToolCalls  []ToolCallMsg `json:"tool_calls,omitempty"`
	ToolCallID string         `json:"tool_call_id,omitempty"`
}

// ToolCallMsg : appel d'outil tel qu'apparaissant dans un message assistant.
type ToolCallMsg struct {
	ID       string  `json:"id"`
	Type     string  `json:"type"`
	Function FnSpec `json:"function"`
}

// FnSpec : nom + arguments JSON bruts.
type FnSpec struct {
	Name      string `json:"name"`
	Arguments string `json:"arguments"`
}

// S : raccourci de contenu.
func S(text string) *string { return &text }

// Session : historique complet d'une conversation avec l'agent.
type Session struct {
	ID       string     `json:"id"`
	Created  float64    `json:"created"`
	Messages []Message  `json:"messages"`
	Provider string     `json:"provider"`
	Model    string     `json:"model"`
	Root     string     `json:"root"`
	Title    string     `json:"title"`
}

func newID() string {
	b := make([]byte, 6)
	if _, err := rand.Read(b); err != nil {
		return fmt.Sprintf("%d", time.Now().UnixNano())
	}
	return hex.EncodeToString(b)
}

// New : nouvelle session vide.
func New() *Session {
	return &Session{ID: newID(), Created: float64(time.Now().Unix())}
}

// Append : ajoute un message.
func (s *Session) Append(m Message) { s.Messages = append(s.Messages, m) }

// AsAPI : messages prets a etre renvoyes au fournisseur (sans les resumes).
func (s *Session) AsAPI() []Message {
	out := make([]Message, 0, len(s.Messages))
	for _, m := range s.Messages {
		if m.Role == "summary" {
			continue
		}
		out = append(out, m)
	}
	return out
}

// LastUserMessage : dernier message utilisateur textuel.
func (s *Session) LastUserMessage() string {
	for i := len(s.Messages) - 1; i >= 0; i-- {
		m := s.Messages[i]
		if m.Role == "user" && m.Content != nil {
			return *m.Content
		}
	}
	return ""
}

// TokenEstimate : estimation grossiere (1 token pour 4 caracteres).
func (s *Session) TokenEstimate() int {
	total := 0
	for _, m := range s.Messages {
		if m.Content != nil {
			total += len(*m.Content) / 4
		} else if len(m.ToolCalls) > 0 {
			total += 64
		}
	}
	return total
}

// CompactContext : remplace les messages anciens par un resume compact.
// Retourne le message resume insere, ou nil si rien a compacter.
func (s *Session) CompactContext(keepRecent int) *Message {
	if len(s.Messages) <= MaxContextMessages {
		return nil
	}
	if keepRecent <= 0 {
		keepRecent = 20
	}
	old := s.Messages[:len(s.Messages)-keepRecent]
	recent := s.Messages[len(s.Messages)-keepRecent:]
	summary := buildSummary(old)
	merged := make([]Message, 0, keepRecent+1)
	merged = append(merged, Message{Role: "summary", Content: S(summary)})
	merged = append(merged, recent...)
	s.Messages = merged
	return &s.Messages[0]
}

func buildSummary(old []Message) string {
	var parts []string
	var tools []string
	userCount := 0
	for _, m := range old {
		switch m.Role {
		case "user":
			userCount++
			if m.Content != nil && *m.Content != "" {
				c := *m.Content
				if len(c) > 120 {
					c = c[:120]
				}
				parts = append(parts, "utilisateur : "+c)
			}
		case "assistant":
			for _, tc := range m.ToolCalls {
				if tc.Function.Name != "" {
					tools = append(tools, tc.Function.Name)
				}
			}
		case "tool":
			if m.Content != nil && strings.Contains(strings.ToLower(*m.Content), "erreur") {
				c := *m.Content
				if len(c) > 100 {
					c = c[:100]
				}
				parts = append(parts, "outil en erreur : "+c)
			}
		}
	}
	lines := []string{"[resume de contexte compacte]"}
	if userCount > 0 {
		lines = append(lines, fmt.Sprintf("%d messages utilisateur anterieurs.", userCount))
	}
	if len(parts) > 0 {
		lines = append(lines, "points cles :")
		if len(parts) > 8 {
			parts = parts[:8]
		}
		for _, p := range parts {
			lines = append(lines, "  - "+p)
		}
	}
	if len(tools) > 0 {
		counts := map[string]int{}
		var order []string
		for _, t := range tools {
			if counts[t] == 0 {
				order = append(order, t)
			}
			counts[t]++
		}
		// tri par frequence decroissante (comme Counter.most_common)
		sort.SliceStable(order, func(i, j int) bool {
			return counts[order[i]] > counts[order[j]]
		})
		var usage []string
		for _, k := range order {
			usage = append(usage, fmt.Sprintf("%s (%d)", k, counts[k]))
		}
		lines = append(lines, "outils utilises : "+strings.Join(usage, ", "))
	}
	return strings.Join(lines, "\n")
}

// Meta : metadonnees d'une session enregistree (vue liste).
type Meta struct {
	ID       string  `json:"id"`
	Title    string  `json:"title"`
	Created  float64 `json:"created"`
	Provider string  `json:"provider"`
	Model    string  `json:"model"`
	Messages int     `json:"messages"`
	Path     string  `json:"path"`
}

// Save : persiste la session sur disque.
func (s *Session) Save(dir string) (string, error) {
	if dir == "" {
		dir = filepath.Join(configDirSafe(), "sessions")
	}
	if err := os.MkdirAll(dir, 0o700); err != nil {
		return "", err
	}
	data, err := json.MarshalIndent(s, "", " ")
	if err != nil {
		return "", err
	}
	path := filepath.Join(dir, s.ID+".json")
	return path, os.WriteFile(path, data, 0o600)
}

func configDirSafe() string {
	base, err := os.UserConfigDir() // %APPDATA% sous Windows, ~/.config sinon
	if err != nil {
		home, _ := os.UserHomeDir()
		base = filepath.Join(home, ".config")
	}
	return filepath.Join(base, "zagent")
}

// List : metadonnees des sessions, de la plus recente a la plus ancienne.
func List(dir string) []Meta {
	if dir == "" {
		dir = filepath.Join(configDirSafe(), "sessions")
	}
	entries, err := os.ReadDir(dir)
	if err != nil {
		return nil
	}
	var items []Meta
	for _, e := range entries {
		if e.IsDir() || filepath.Ext(e.Name()) != ".json" {
			continue
		}
		data, err := os.ReadFile(filepath.Join(dir, e.Name()))
		if err != nil {
			continue
		}
		var m map[string]any
		if json.Unmarshal(data, &m) != nil {
			continue
		}
		meta := Meta{ID: strings.TrimSuffix(e.Name(), ".json"), Title: "-", Path: filepath.Join(dir, e.Name())}
		if v, ok := m["id"].(string); ok && v != "" {
			meta.ID = v
		}
		if v, ok := m["title"].(string); ok && v != "" {
			meta.Title = v
		}
		if v, ok := m["created"].(float64); ok {
			meta.Created = v
		}
		if v, ok := m["provider"].(string); ok {
			meta.Provider = v
		}
		if v, ok := m["model"].(string); ok {
			meta.Model = v
		}
		if v, ok := m["messages"].([]any); ok {
			meta.Messages = len(v)
		}
		items = append(items, meta)
	}
	sort.SliceStable(items, func(i, j int) bool { return items[i].Created > items[j].Created })
	return items
}

// Load : charge une session par identifiant, ou nil si introuvable.
func Load(id, dir string) *Session {
	if dir == "" {
		dir = filepath.Join(configDirSafe(), "sessions")
	}
	path := filepath.Join(dir, id+".json")
	data, err := os.ReadFile(path)
	if err != nil {
		return nil
	}
	var s Session
	if json.Unmarshal(data, &s) != nil {
		return nil
	}
	if s.ID == "" {
		s.ID = id
	}
	return &s
}
