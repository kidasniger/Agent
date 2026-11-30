// Package mock : fournisseur deterministe pour les tests et le mode dev.
//
// Scenario type d'un tour (fidele aux tests Python tests/fake_server.py) :
//   hop 1 : appels d'outils list_dir + read_file + update_todos
//   hop 2 : appel d'outil write_file (declenche la confirmation)
//   hop 3 : reponse texte finale
package mock

import (
	"context"
	"sync"

	"zagent/desktop/internal/provider"
)

// script : scenario du tour courant (par message utilisateur).
type step struct {
	toolCalls []map[string]any // appels d'outils de ce hop
	text      string           // texte final si pas d'appels
}

// Chatter : mock de fournisseur.
type Chatter struct {
	mu       sync.Mutex
	model    string
	hop      int  // hop courant dans le tour en cours
	seenUser int  // nombre de messages utilisateur deja vus
}

// NewChatter : mock avec le scenario standard de demonstration.
func NewChatter() *Chatter {
	return &Chatter{model: "glm-4.7-mock"}
}

// Chat : produit les evenements du scenario.
// Le scenario avance par hop a l'interieur d'un meme tour ; un nouveau
// message utilisateur dans l'historique rearme le scenario.
func (c *Chatter) Chat(ctx context.Context, messages []map[string]any,
	tools []map[string]any, temperature float64, stream bool) (<-chan provider.Event, error) {

	// nombre de messages utilisateur dans l'historique (systeme exclu)
	userCount := 0
	for _, m := range messages {
		if role, _ := m["role"].(string); role == "user" {
			userCount++
		}
	}
	c.mu.Lock()
	if userCount > c.seenUser {
		c.seenUser = userCount
		c.hop = 0 // nouveau tour : scenario rearme
	}
	c.hop++
	hop := c.hop
	c.mu.Unlock()

	ch := make(chan provider.Event, 8)
	go func() {
		defer close(ch)
		switch hop {
		case 1:
			ch <- provider.Event{Type: "tool_calls", Calls: []map[string]any{
				call("call-1", "list_dir", `{"path":"."}`),
			}}
			ch <- provider.Event{Type: "usage", Prompt: 220, Completion: 4}
		case 2:
			ch <- provider.Event{Type: "tool_calls", Calls: []map[string]any{
				call("call-2", "update_todos", `{"todos":[{"text":"inventorier le projet","done":true},{"text":"corriger le bug","active":true}]}`),
			}}
			ch <- provider.Event{Type: "usage", Prompt: 280, Completion: 6}
		default:
			// texte final en fragments (comme un vrai flux SSE)
			fragments := []string{"voici ", "le resultat ", "de l'analyse.\n\n",
				"**structure detectee** :\n",
				"- deux modules\n- un fichier de configuration\n",
				"```go\nfunc main() {}\n```\n"}
			for _, f := range fragments {
				ch <- provider.Event{Type: "delta", Text: f}
			}
			ch <- provider.Event{Type: "usage", Prompt: 350, Completion: 48}
			ch <- provider.Event{Type: "final"}
		}
	}()
	return ch, nil
}

func call(id, name, args string) map[string]any {
	return map[string]any{
		"id":       id,
		"type":     "function",
		"function": map[string]any{"name": name, "arguments": args},
	}
}

func (c *Chatter) SetModel(m string) {
	c.mu.Lock()
	c.model = m
	c.mu.Unlock()
}

func (c *Chatter) Model() string {
	c.mu.Lock()
	defer c.mu.Unlock()
	return c.model
}
