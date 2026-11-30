// Tests : provider - SSE, function calling, erreurs, retry/repli
// (fidele aux tests Python test_core.py + fake_server.py).
package provider

import (
	"context"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"
	"time"
)

func TestChatNonStreamJSON(t *testing.T) {
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("Content-Type", "application/json")
		w.Write([]byte(`{
			"choices": [{
				"message": {
					"content": "bonjour le monde"
				}
			}],
			"usage": {"prompt_tokens": 12, "completion_tokens": 7}
		}`))
	}))
	defer srv.Close()

	c := New(srv.URL, "cle", "glm-4.7")
	ch, err := c.Chat(context.Background(), []map[string]any{
		{"role": "user", "content": "salut"},
	}, nil, 0.3, false)
	if err != nil {
		t.Fatal(err)
	}
	var text string
	var usage, final int
	for ev := range ch {
		switch ev.Type {
		case "delta":
			text += ev.Text
		case "usage":
			usage = ev.Prompt + ev.Completion
		case "final":
			final++
		}
	}
	if text != "bonjour le monde" {
		t.Fatalf("texte inattendu : %q", text)
	}
	if usage != 19 {
		t.Fatalf("usage inattendu : %d", usage)
	}
	if final != 1 {
		t.Fatalf("final emis %d fois", final)
	}
}

func TestChatSSEStreamEtToolCalls(t *testing.T) {
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("Content-Type", "text/event-stream")
		flusher := w.(http.Flusher)
		for _, msg := range []string{
			`data: {"choices":[{"delta":{"content":"frag1 "}}]}`,
			`data: {"choices":[{"delta":{"content":"frag2"}}]}`,
			`data: {"choices":[{"delta":{"tool_calls":[{"index":0,"id":"call-1","function":{"name":"read_file","arguments":""}}]}}]}`,
			`data: {"choices":[{"delta":{"tool_calls":[{"index":0,"function":{"arguments":"{\"pa"}}]}}]}`,
			`data: {"choices":[{"delta":{"tool_calls":[{"index":0,"function":{"arguments":"th\":\"a.txt\"}"}}]}}]}`,
			`data: {"choices":[{"delta":{}}],"usage":{"prompt_tokens":100,"completion_tokens":9}}`,
			`data: [DONE]`,
		} {
			w.Write([]byte(msg + "\n"))
			w.Write([]byte("\n"))
			flusher.Flush()
		}
	}))
	defer srv.Close()

	c := New(srv.URL, "cle", "glm-4.7")
	ch, err := c.Chat(context.Background(), []map[string]any{
		{"role": "user", "content": "lis a.txt"},
	}, nil, 0.3, true)
	if err != nil {
		t.Fatal(err)
	}
	var text string
	var calls []map[string]any
	var usage int
	for ev := range ch {
		switch ev.Type {
		case "delta":
			text += ev.Text
		case "tool_calls":
			calls = append(calls, ev.Calls...)
		case "usage":
			usage = ev.Prompt
		}
	}
	if text != "frag1 frag2" {
		t.Fatalf("texte inattendu : %q", text)
	}
	if len(calls) != 1 {
		t.Fatalf("appels inattendus : %v", calls)
	}
	fn := calls[0]["function"].(map[string]any)
	if calls[0]["id"] != "call-1" {
		t.Fatalf("id inattendu : %v", calls[0]["id"])
	}
	if fn["name"] != "read_file" {
		t.Fatalf("nom inattendu : %v", fn["name"])
	}
	if fn["arguments"] != `{"path":"a.txt"}` {
		t.Fatalf("arguments inattendus : %v", fn["arguments"])
	}
	if usage != 100 {
		t.Fatalf("usage inattendu : %d", usage)
	}
}

func TestChatErreurExpliquee(t *testing.T) {
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		w.WriteHeader(http.StatusUnauthorized)
		w.Write([]byte(`{"error":{"message":"cle invalide"}}`))
	}))
	defer srv.Close()
	c := New(srv.URL, "cle", "glm-4.7")
	_, err := c.Chat(context.Background(), []map[string]any{{"role": "user", "content": "x"}}, nil, 0.3, true)
	if err == nil {
		t.Fatal("erreur non remontee")
	}
	for _, want := range []string{"HTTP 401", "cle invalide", "cle API invalide ou absente"} {
		if !strings.Contains(err.Error(), want) {
			t.Fatalf("attendu %q dans : %v", want, err)
		}
	}
}

func TestChatErreurQuota(t *testing.T) {
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		w.WriteHeader(http.StatusTooManyRequests)
		w.Write([]byte(`{"error":{"message":"rate limit"}}`))
	}))
	defer srv.Close()
	c := New(srv.URL, "cle", "glm-4.7")
	_, err := c.Chat(context.Background(), []map[string]any{{"role": "user", "content": "x"}}, nil, 0.3, true)
	if err == nil || !strings.Contains(err.Error(), "quota ou debit depasse") {
		t.Fatalf("erreur inattendue : %v", err)
	}
}

func TestChatReseauIndisponible(t *testing.T) {
	c := New("http://127.0.0.1:1", "cle", "glm-4.7")
	_, err := c.Chat(context.Background(), []map[string]any{{"role": "user", "content": "x"}}, nil, 0.3, true)
	if err == nil || !strings.Contains(err.Error(), "reseau indisponible") {
		t.Fatalf("erreur inattendue : %v", err)
	}
}

// compteur : client de test comptant les requetes.
type countingClient struct {
	models []string
	calls  int
	fail   int // nombre d'echecs avant succes
}

func (cc *countingClient) Chat(ctx context.Context, messages []map[string]any,
	tools []map[string]any, temperature float64, stream bool) (<-chan Event, error) {
	cc.calls++
	if cc.calls <= cc.fail {
		return nil, &ProviderError{Msg: "HTTP 429 : quota"}
	}
	ch := make(chan Event, 1)
	ch <- Event{Type: "final"}
	close(ch)
	return ch, nil
}
func (cc *countingClient) SetModel(m string) { cc.models = append(cc.models, m) }
func (cc *countingClient) Model() string     { return "m" }

func TestRetryingSuccesApresTentative(t *testing.T) {
	cc := &countingClient{fail: 1}
	r := NewRetrying(cc, "", 2)
	r.Sleep = func(ctx context.Context, d time.Duration) {} // instantanne
	ch, err := r.Chat(context.Background(), nil, nil, 0.3, true)
	if err != nil || ch == nil {
		t.Fatalf("repli echoue : %v", err)
	}
	if cc.calls != 2 {
		t.Fatalf("attendu 2 appels, eu %d", cc.calls)
	}
}

func TestRetryingPermanenteImmmediate(t *testing.T) {
	failing := &permFail{}
	r := NewRetrying(failing, "modele-repli", 3)
	r.Sleep = func(ctx context.Context, d time.Duration) {}
	if _, err := r.Chat(context.Background(), nil, nil, 0.3, true); err == nil {
		t.Fatal("erreur permanente non remontee")
	}
	if failing.calls != 1 {
		t.Fatalf("erreur permanente doit arreter immediatement, appels : %d", failing.calls)
	}
}

type permFail struct{ calls int }

func (p *permFail) Chat(ctx context.Context, messages []map[string]any,
	tools []map[string]any, temperature float64, stream bool) (<-chan Event, error) {
	p.calls++
	return nil, &ProviderError{Msg: "HTTP 401 : cle invalide"}
}
func (p *permFail) SetModel(m string) {}
func (p *permFail) Model() string      { return "m" }

func TestRetryingRepliDeModele(t *testing.T) {
	inner := &countingClient{fail: 2} // 2 echecs temporaires puis succes
	r := NewRetrying(inner, "modele-repli", 2)
	r.Sleep = func(ctx context.Context, d time.Duration) {}
	// les 2 tentatives echouent -> repli sur modele-repli, 3e appel reussit
	ch, err := r.Chat(context.Background(), nil, nil, 0.3, true)
	if err != nil {
		t.Fatalf("repli non effectue : %v", err)
	}
	if inner.calls != 3 {
		t.Fatalf("attendu 3 appels (2 + repli), eu %d", inner.calls)
	}
	if len(inner.models) != 1 || inner.models[0] != "modele-repli" {
		t.Fatalf("modele de repli non applique : %v", inner.models)
	}
	_ = ch
}
