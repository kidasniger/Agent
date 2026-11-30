// Boucle agentique : dialogue utilisateur -> modele -> outils -> reponse.
// Fidele a zagent/agent.py (SYSTEM_PROMPT, TurnStats, run_turn).
package agent

import (
	"context"
	"encoding/json"
	"fmt"
	"strings"

	"zagent/desktop/internal/config"
	"zagent/desktop/internal/provider"
	"zagent/desktop/internal/security"
	"zagent/desktop/internal/session"
	"zagent/desktop/internal/tools"
)

// SystemPrompt : prompt systeme du modele (identique au Python).
const SystemPrompt = `Tu es ZAgent, un agent de code qui travaille dans le projet ouvert a la racine indiquee.
Regles de conduite :
- commence par lire les fichiers concernes avant de modifier quoi que ce soit
- pour corriger un bug, recherche les symboles avec search_in_files
- propose des modifications minimales et explique chaque changement
- apres chaque modification, execute les tests si le projet en a
- maintiens la liste de taches avec update_todos a chaque etape marquante
- reponds en francais de maniere concise et technique
- n'invente jamais un contenu de fichier : lis-le d'abord
`

// TurnStats : bilan d'un tour d'agent (identique au Python).
type TurnStats struct {
	Hops       int      `json:"hops"`
	Tools      int      `json:"tools"`
	TokensIn   int      `json:"tokens_in"`
	TokensOut  int      `json:"tokens_out"`
	Errors     []string `json:"errors"`
}

// Ev : evenement emis vers l'UI pendant un tour.
//
//	Kind = "delta"      -> Text
//	Kind = "tool_start" -> Name
//	Kind = "tool_done"  -> Name, OK, Detail
//	Kind = "usage"      -> In, Out
//	Kind = "turn_end"   -> Stats
//	Kind = "error"      -> Message
type Ev struct {
	Kind    string     `json:"kind"`
	Text    string     `json:"text,omitempty"`
	Name    string     `json:"name,omitempty"`
	OK      bool      `json:"ok,omitempty"`
	Detail  string     `json:"detail,omitempty"`
	In      int        `json:"in,omitempty"`
	Out     int        `json:"out,omitempty"`
	Stats   *TurnStats `json:"stats,omitempty"`
	Message string     `json:"message,omitempty"`
}

// Agent : orchestrateur principal du logiciel.
type Agent struct {
	Config  config.Config
	Root    string
	Session *session.Session
	APIKey  string

	Policy *security.Policy
	Ctx    *tools.Context
	Toolbox *tools.Toolbox

	client provider.Chatter // construit a la demande

	// autoAccept ce tour : commande "t" (cette fois seulement)
	pendingText strings.Builder
}

// New : construit l'agent pour une racine et une configuration.
func New(cfg config.Config, root string, sess *session.Session, apiKey string) *Agent {
	if sess == nil {
		sess = session.New()
	}
	a := &Agent{Config: cfg, Root: root, Session: sess, APIKey: apiKey}
	a.Policy = security.New(root, cfg.ReadMode, cfg.WriteMode, cfg.ShellMode)
	a.Ctx = &tools.Context{
		Policy:         a.Policy,
		Root:           root,
		Todos:          nil,
		Propositions:   nil,
		ConfirmHandler: nil,
	}
	a.Toolbox = tools.BuildToolbox(a.Ctx)
	if a.Session.Provider == "" {
		a.Session.Provider = cfg.Provider
	}
	if a.Session.Model == "" {
		a.Session.Model = cfg.Model
	}
	if a.Session.Root == "" {
		a.Session.Root = root
	}
	return a
}

// Client : client de chat (construit paresseusement comme le Python).
func (a *Agent) Client() (provider.Chatter, error) {
	if a.client != nil {
		return a.client, nil
	}
	key := a.APIKey
	if key == "" {
		key = a.Config.APIKey("")
	}
	if key == "" {
		return nil, &provider.ProviderError{Msg: "aucune cle API configuree " +
			"(ZAI_API_KEY attendu en variable d'environnement, voir README)"}
	}
	base, err := a.Config.BaseURL()
	if err != nil {
		return nil, err
	}
	model := a.Session.Model
	if model == "" {
		model = a.Config.Model
	}
	inner := provider.New(base, key, model)
	var fallback string
	if list := a.Config.ModelList(); len(list) > 1 {
		fallback = list[1].ID
	}
	a.client = provider.NewRetrying(inner, fallback, 2)
	return a.client, nil
}

// SetClient : installe un client (mock) pour les tests.
func (a *Agent) SetClient(c provider.Chatter) { a.client = c }

// SwitchModel : change de modele pour la suite de la session.
func (a *Agent) SwitchModel(modelID string) {
	a.Session.Model = modelID
	if a.client != nil {
		a.client.SetModel(modelID)
	}
}

// RunTurn : execute un tour complet, en emettant des evenements.
// Fidele a run_turn du Python : memes evenements, memes messages de session.
func (a *Agent) RunTurn(ctx context.Context, userInput string, emit func(Ev)) {
	a.Session.Append(session.Message{Role: "user", Content: session.S(userInput)})
	if a.Session.Title == "" {
		t := userInput
		if len(t) > 60 {
			t = t[:60]
		}
		a.Session.Title = t
	}

	stats := &TurnStats{Errors: []string{}}
	messages := a.buildMessages()

	for hop := 0; hop < a.Config.MaxHops; hop++ {
		if ctx.Err() != nil {
			break
		}
		stats.Hops = hop + 1
		var calls []tools.ToolCall

		client, err := a.Client()
		if err == nil {
			err = a.consumeChat(ctx, client, messages, a.Toolbox.Schemas(), emit, stats, &calls)
		}
		if err != nil {
			stats.Errors = append(stats.Errors, err.Error())
			emit(Ev{Kind: "error", Message: err.Error()})
			break
		}

		if len(calls) > 0 {
			assistantMsg := session.Message{
				Role:      "assistant",
				Content:   nil,
				ToolCalls: make([]session.ToolCallMsg, len(calls)),
			}
			for i, c := range calls {
				assistantMsg.ToolCalls[i] = c.ToAssistantMsg()
			}
			a.Session.Append(assistantMsg)
			messages = append(messages, msgToAPI(assistantMsg))
			for _, call := range calls {
				emit(Ev{Kind: "tool_start", Name: call.Name})
				result := a.Toolbox.Execute(call)
				stats.Tools++
				detail := ""
				if result.Content != "" {
					detail = firstLine(result.Content)
					if len(detail) > 120 {
						detail = detail[:120]
					}
				}
				emit(Ev{Kind: "tool_done", Name: call.Name, OK: result.OK, Detail: detail})
				a.Session.Append(result.ToAPI())
				messages = append(messages, msgToAPI(result.ToAPI()))
			}
			continue // nouveau hop : le modele reagit aux resultats
		}

		// reponse texte finale
		finalText := a.pendingText.String()
		a.pendingText.Reset()
		if finalText != "" {
			a.Session.Append(session.Message{Role: "assistant", Content: session.S(finalText)})
		}
		break
	}

	a.Session.CompactContext(20)
	emit(Ev{Kind: "turn_end", Stats: stats})
}

// consumeChat : consomme le flux d'evenements du client pour un hop.
func (a *Agent) consumeChat(ctx context.Context, client provider.Chatter,
	messages []map[string]any, schemas []map[string]any, emit func(Ev),
	stats *TurnStats, callsOut *[]tools.ToolCall) error {

	ch, err := client.Chat(ctx, messages, schemas, a.Config.Temperature, true)
	if err != nil {
		return err
	}
	for {
		select {
		case <-ctx.Done():
			return ctx.Err()
		case ev, ok := <-ch:
			if !ok {
				return nil
			}
			switch ev.Type {
			case "delta":
				a.pendingText.WriteString(ev.Text)
				emit(Ev{Kind: "delta", Text: ev.Text})
			case "usage":
				stats.TokensIn += ev.Prompt
				stats.TokensOut += ev.Completion
				emit(Ev{Kind: "usage", In: stats.TokensIn, Out: stats.TokensOut})
			case "tool_calls":
				for _, m := range ev.Calls {
					*callsOut = append(*callsOut, tools.ParseToolCallPayload(m))
				}
			}
		}
	}
}

// buildMessages : systeme + historique + garde au fil (comme _build_messages).
func (a *Agent) buildMessages() []map[string]any {
	sys := SystemPrompt +
		"\nrepertoire du projet : " + a.Root +
		"\nfournisseur : " + a.Config.Provider
	msgs := []map[string]any{{"role": "system", "content": sys}}
	for _, m := range a.Session.AsAPI() {
		msgs = append(msgs, msgToAPI(m))
	}
	return msgs
}

// msgToAPI : message de session en format map pour la requete JSON.
func msgToAPI(m session.Message) map[string]any {
	out := map[string]any{"role": m.Role}
	if m.Content != nil {
		out["content"] = *m.Content
	} else {
		out["content"] = nil
	}
	if len(m.ToolCalls) > 0 {
		var tcs []map[string]any
		for _, tc := range m.ToolCalls {
			var fn map[string]any
			json.Unmarshal([]byte(tc.Function.Arguments), &fn) // arguments deja JSON
			if fn == nil {
				fn = map[string]any{}
			}
			tcs = append(tcs, map[string]any{
				"id":       tc.ID,
				"type":     tc.Type,
				"function": map[string]any{"name": tc.Function.Name, "arguments": tc.Function.Arguments},
			})
		}
		out["tool_calls"] = tcs
	}
	if m.ToolCallID != "" {
		out["tool_call_id"] = m.ToolCallID
	}
	return out
}

// firstLine : premiere ligne d'un texte multi-lignes.
func firstLine(s string) string {
	if i := strings.IndexByte(s, '\n'); i >= 0 {
		return s[:i]
	}
	return s
}

// SaveSession : persiste la session.
func (a *Agent) SaveSession() (string, error) {
	return a.Session.Save(a.Config.HistoryRoot())
}

// ResetSession : nouvelle session vierge (l'ancienne etant sauvegardee
// par l'appelant), en conservant fournisseur/modele/racine.
func (a *Agent) ResetSession() {
	old := a.Session
	fresh := session.New()
	fresh.Provider = old.Provider
	fresh.Model = old.Model
	fresh.Root = old.Root
	a.Session = fresh
}

// ApplyConfig : remplace la configuration (apres modification via l'UI)
// et met a jour la politique de securite en consequence.
func (a *Agent) ApplyConfig(cfg config.Config) {
	a.Config = cfg
	a.Policy.SetMode("read", cfg.ReadMode)
	a.Policy.SetMode("write", cfg.WriteMode)
	a.Policy.SetMode("shell", cfg.ShellMode)
	// le client existant garde l'ancien modele : on le reconstruit
	a.client = nil
}

var _ = fmt.Sprintf
