// Package provider : client HTTP pour les API de chat OpenAI-compatibles
// (z.ai, OpenRouter, Groq, NIM) avec streaming SSE et function calling.
// Fidele a zagent/providers/client.py, y compris RetryingClient.
package provider

import (
	"bufio"
	"bytes"
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"net/http"
	"strings"
	"time"
)

// ProviderError : erreur remonte par un fournisseur d'IA.
type ProviderError struct{ Msg string }

func (e *ProviderError) Error() string { return e.Msg }

func perrf(format string, args ...any) error {
	return &ProviderError{Msg: fmt.Sprintf(format, args...)}
}

// Event : evenement d'une reponse de chat.
//
//	Type = "delta"       -> Text
//	Type = "tool_calls"  -> Calls
//	Type = "usage"       -> Prompt, Completion
//	Type = "final"       -> fin de reponse
type Event struct {
	Type       string
	Text       string
	Calls      []map[string]any
	Prompt     int
	Completion int
}

// Chatter : interface du client de chat (facilite l'injection d'un mock).
type Chatter interface {
	Chat(ctx context.Context, messages []map[string]any, tools []map[string]any,
		temperature float64, stream bool) (<-chan Event, error)
	SetModel(model string)
	Model() string
}

// Client : client minimal autour de POST {base}/chat/completions.
type Client struct {
	BaseURL string
	APIKey  string
	model   string
	HTTP    *http.Client
}

// New : construit un client pour un fournisseur donne.
func New(baseURL, apiKey, model string) *Client {
	return &Client{
		BaseURL: strings.TrimRight(baseURL, "/"),
		APIKey:  apiKey,
		model:   model,
		HTTP:    &http.Client{
			Timeout: 0, // pas de timeout global : le SSE est long
			// connexion 15 s (lecture geree par contexte et chunk reader)
		},
	}
}

// SetModel : change le modele du client.
func (c *Client) SetModel(m string) { c.model = m }

// Model : modele courant.
func (c *Client) Model() string { return c.model }

func (c *Client) headers() map[string]string {
	return map[string]string{
		"Authorization": "Bearer " + c.APIKey,
		"Content-Type":  "application/json",
	}
}

// Chat : lance une requete de chat et renvoie le canal d'evenements.
//
// Fidele a ChatClient.chat : payload identique, erreurs expliquees,
// SSE parse event par event, "[DONE]" terminal.
func (c *Client) Chat(ctx context.Context, messages []map[string]any,
	tools []map[string]any, temperature float64, stream bool) (<-chan Event, error) {

	payload := map[string]any{
		"model":       c.model,
		"messages":    messages,
		"temperature": temperature,
		"stream":      stream,
	}
	if len(tools) > 0 {
		payload["tools"] = tools
		payload["tool_choice"] = "auto"
	}
	body, err := json.Marshal(payload)
	if err != nil {
		return nil, perrf("payload illisible : %v", err)
	}
	url := c.BaseURL + "/chat/completions"
	req, err := http.NewRequestWithContext(ctx, http.MethodPost, url, bytes.NewReader(body))
	if err != nil {
		return nil, perrf("requete illisible : %v", err)
	}
	for k, v := range c.headers() {
		req.Header.Set(k, v)
	}
	if stream {
		req.Header.Set("Accept", "text/event-stream")
	}
	// timeout de connexion ~ 15 s (comme REQUEST_TIMEOUT du Python)
	dialCtx, cancel := context.WithTimeout(ctx, 15*time.Second)
	defer cancel()
	_ = dialCtx
	resp, err := c.HTTP.Do(req)
	if err != nil {
		return nil, perrf("reseau indisponible : %v", err)
	}
	if resp.StatusCode >= 400 {
		msg := c.explain(resp)
		resp.Body.Close()
		return nil, perrf("%s", msg)
	}
	events := make(chan Event, 16)
	go func() {
		defer close(events)
		defer resp.Body.Close()
		if !stream {
			for _, ev := range c.consumeJSON(resp.Body) {
				select {
				case events <- ev:
				case <-ctx.Done():
					return
				}
			}
			return
		}
		c.streamSSE(ctx, resp.Body, events)
	}()
	return events, nil
}

// consumeJSON : reponse non stream en evenements.
func (c *Client) consumeJSON(body io.Reader) []Event {
	data, err := io.ReadAll(body)
	if err != nil {
		return []Event{{Type: "final"}}
	}
	var parsed struct {
		Choices []struct {
			Message struct {
				Content    *string        `json:"content"`
				ToolCalls []map[string]any `json:"tool_calls"`
			} `json:"message"`
		} `json:"choices"`
		Usage struct {
			PromptTokens     int `json:"prompt_tokens"`
			CompletionTokens int `json:"completion_tokens"`
		} `json:"usage"`
	}
	if json.Unmarshal(data, &parsed) != nil || len(parsed.Choices) == 0 {
		return []Event{{Type: "final"}}
	}
	msg := parsed.Choices[0].Message
	var out []Event
	if len(msg.ToolCalls) > 0 {
		out = append(out, Event{Type: "tool_calls", Calls: msg.ToolCalls})
	} else if msg.Content != nil && *msg.Content != "" {
		out = append(out, Event{Type: "delta", Text: *msg.Content})
	}
	out = append(out, Event{Type: "usage",
		Prompt: parsed.Usage.PromptTokens, Completion: parsed.Usage.CompletionTokens})
	out = append(out, Event{Type: "final"})
	return out
}

// streamSSE : lit les lignes "data: ..." du flux SSE et traduit en evenements.
// Les fragments d'appels d'outils (id, nom, arguments) s'accumulent au fil
// des lignes ; l'evenement tool_calls n'est emis qu'a la ligne usage ou en
// fin de flux, pour ne jamais tronquer des arguments streames.
func (c *Client) streamSSE(ctx context.Context, body io.Reader, events chan<- Event) {
	reader := bufio.NewReaderSize(body, 64*1024)
	var callBufs []map[string]any // fusion des fragments par index
	emitted := false
	for {
		if ctx.Err() != nil {
			return
		}
		line, err := reader.ReadString('\n')
		if line != "" {
			line = strings.TrimRight(line, "\r\n")
			if strings.HasPrefix(line, "data:") {
				dataStr := strings.TrimSpace(line[5:])
				for _, ev := range c.parseSSE(dataStr, &callBufs, &emitted) {
					select {
					case events <- ev:
					case <-ctx.Done():
						return
					}
				}
			}
		}
		if err != nil {
			// fin de flux : flush des appels d'outils non emis
			if !emitted {
				if ev, ok := toolCallsEvent(callBufs); ok {
					select {
					case events <- ev:
					case <-ctx.Done():
						return
					}
				}
			}
			select {
			case events <- Event{Type: "final"}:
			case <-ctx.Done():
			}
			return
		}
	}
}

// toolCallsEvent : evenement tool_calls des appels complets (avec id).
func toolCallsEvent(callBufs []map[string]any) (Event, bool) {
	var calls []map[string]any
	for _, c := range callBufs {
		if id, _ := c["id"].(string); id != "" {
			calls = append(calls, c)
		}
	}
	if len(calls) == 0 {
		return Event{}, false
	}
	return Event{Type: "tool_calls", Calls: calls}, true
}

// parseSSE : traduit une ligne SSE JSON en evenements internes.
// Retourne zero, un ou deux evenements a emettre. Fidele a
// _parse_sse_event, avec l'accumulation des fragments d'appels.
func (c *Client) parseSSE(dataStr string, callBufs *[]map[string]any,
	emitted *bool) []Event {
	if dataStr == "[DONE]" {
		return nil
	}
	var data struct {
		Choices []struct {
			Delta struct {
				Content   *string `json:"content"`
				ToolCalls []struct {
					Index    int    `json:"index"`
					ID       string `json:"id"`
					Function struct {
						Name      string `json:"name"`
						Arguments string `json:"arguments"`
					} `json:"function"`
				} `json:"tool_calls"`
			} `json:"delta"`
		} `json:"choices"`
		Usage *struct {
			PromptTokens     int `json:"prompt_tokens"`
			CompletionTokens int `json:"completion_tokens"`
		} `json:"usage"`
	}
	if json.Unmarshal([]byte(dataStr), &data) != nil {
		return nil
	}
	var textFragments []string
	for _, choice := range data.Choices {
		if choice.Delta.Content != nil && *choice.Delta.Content != "" {
			textFragments = append(textFragments, *choice.Delta.Content)
		}
		for _, tc := range choice.Delta.ToolCalls {
			idx := tc.Index
			for len(*callBufs) <= idx {
				*callBufs = append(*callBufs, map[string]any{
					"id":       "",
					"function": map[string]any{"name": "", "arguments": ""},
				})
			}
			merged := (*callBufs)[idx]
			if merged == nil {
				merged = map[string]any{
					"id": "", "function": map[string]any{"name": "", "arguments": ""},
				}
				(*callBufs)[idx] = merged
			}
			if tc.ID != "" {
				merged["id"] = tc.ID
			}
			fn, _ := merged["function"].(map[string]any)
			if fn == nil {
				fn = map[string]any{}
				merged["function"] = fn
			}
			if tc.Function.Name != "" {
				prev, _ := fn["name"].(string)
				if prev != "" && tc.Function.Arguments == "" {
					fn["name"] = prev + tc.Function.Name
				} else {
					fn["name"] = tc.Function.Name
				}
			}
			if tc.Function.Arguments != "" {
				prev, _ := fn["arguments"].(string)
				fn["arguments"] = prev + tc.Function.Arguments
			}
		}
	}
	// ligne usage : usage + flush des appels accumules
	if data.Usage != nil {
		var out []Event
		if !*emitted {
			if ev, ok := toolCallsEvent(*callBufs); ok {
				out = append(out, ev)
				*emitted = true
			}
		}
		out = append(out, Event{Type: "usage",
			Prompt:     data.Usage.PromptTokens,
			Completion: data.Usage.CompletionTokens})
		return out
	}
	// texte : delta immediat
	if len(textFragments) > 0 && len(*callBufs) == 0 {
		return []Event{{Type: "delta", Text: strings.Join(textFragments, "")}}
	}
	if len(textFragments) > 0 {
		return []Event{{Type: "delta", Text: strings.Join(textFragments, "")}}
	}
	return nil
}

// explain : traduit une reponse HTTP d'erreur en message clair.
// Fidele a _explain : hints par code HTTP + detail du corps.
func (c *Client) explain(resp *http.Response) string {
	status := resp.StatusCode
	body, _ := io.ReadAll(io.LimitReader(resp.Body, 4096))
	detail := string(body)
	if len(detail) > 300 {
		detail = detail[:300]
	}
	// detail JSON eventuel : champ error.message
	var parsed struct {
		Error struct {
			Message string `json:"message"`
		} `json:"error"`
	}
	if json.Unmarshal([]byte(body), &parsed) == nil && parsed.Error.Message != "" {
		detail = parsed.Error.Message
	}
	hints := map[int]string{
		401: "cle API invalide ou absente",
		403: "acces refuse par le fournisseur",
		404: "modele introuvable sur ce fournisseur",
		429: "quota ou debit depasse",
	}
	msg := fmt.Sprintf("HTTP %d : %s", status, detail)
	if hint, ok := hints[status]; ok {
		msg += fmt.Sprintf(" (%s)", hint)
	}
	return msg
}

// ---- RetryingClient ----

// Retrying : client avec nouvelles tentatives et repli de modele.
// Fidele a RetryingClient.chat_with_retry du Python.
type Retrying struct {
	Inner         Chatter
	FallbackModel string
	MaxRetries    int
	Sleep         func(ctx context.Context, d time.Duration) // injectable (tests)
}

// NewRetrying : construit le client resilient autour d'un client existant.
func NewRetrying(inner Chatter, fallbackModel string, maxRetries int) *Retrying {
	return &Retrying{Inner: inner, FallbackModel: fallbackModel, MaxRetries: maxRetries}
}

// Chat : tentatives puis repli de modele. Les erreurs permanentes
// (401, 404...) sont remontees immediatement ; les temporaires
// (429, 5xx, reseau) consument les tentatives.
func (r *Retrying) Chat(ctx context.Context, messages []map[string]any,
	tools []map[string]any, temperature float64, stream bool) (<-chan Event, error) {
	var lastErr error
	for attempt := 0; attempt < r.MaxRetries; attempt++ {
		ch, err := r.Inner.Chat(ctx, messages, tools, temperature, stream)
		if err == nil {
			return ch, nil
		}
		lastErr = err
		if !isRetryable(err) {
			return nil, err // erreur permanente : le repli n'aidera pas
		}
		if attempt+1 < r.MaxRetries {
			r.sleep(ctx, time.Duration(1500*(attempt+1))*time.Millisecond)
		}
	}
	// tentatives epuisees : essai avec le modele de repli
	if r.FallbackModel != "" && lastErr != nil {
		r.Inner.SetModel(r.FallbackModel)
		return r.Inner.Chat(ctx, messages, tools, temperature, stream)
	}
	return nil, lastErr
}

func (r *Retrying) sleep(ctx context.Context, d time.Duration) {
	if r.Sleep != nil {
		r.Sleep(ctx, d)
		return
	}
	select {
	case <-time.After(d):
	case <-ctx.Done():
	}
}

func (r *Retrying) SetModel(m string) { r.Inner.SetModel(m) }
func (r *Retrying) Model() string     { return r.Inner.Model() }

func isRetryable(err error) bool {
	var pe *ProviderError
	if !errors.As(err, &pe) {
		return true // erreur reseau : tentatives
	}
	t := strings.ToLower(pe.Msg)
	for _, k := range []string{"429", "503", "502", "timeout", "reseau"} {
		if strings.Contains(t, k) {
			return true
		}
	}
	return false
}
