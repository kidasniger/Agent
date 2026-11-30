// Base des outils : registre, schemas JSON, execution et confirmation.
// Fidele a zagent/tools/base.py.
package tools

import (
	"encoding/json"
	"errors"
	"fmt"
	"os"
	"path/filepath"
	"sort"
	"strings"
	"time"

	"zagent/desktop/internal/security"
	"zagent/desktop/internal/session"
)

// Limites identiques au Python.
const (
	MaxFileBytes   = 2 * 1024 * 1024 // 2 Mo : au-dela, lecture refusee
	MaxOutputChars = 8000            // troncature des resultats renvoyes au modele
	MaxSearchHits  = 50
)

// Proposition : ecriture proposee par l'agent, en attente de confirmation.
type Proposition struct {
	Path       string `json:"path"`
	NewContent *string `json:"new_content"` // nil = suppression
	OldContent *string `json:"old_content"`
	Kind       string `json:"kind"` // "create" | "edit" | "delete" | "command"
	Summary    string `json:"summary"`
}

// DiffJSON : representation d'une proposition pour l'UI (avec le diff calcule).
type DiffJSON struct {
	Kind    string `json:"kind"`
	Path    string `json:"path"`
	Summary string `json:"summary"`
	Diff    string `json:"diff"`
}

// ToolCall : un appel d'outil demande par le modele.
type ToolCall struct {
	ID        string
	Name      string
	Arguments map[string]any
}

// ToolResult : resultat d'execution d'un outil, renvoye au modele.
type ToolResult struct {
	CallID  string
	Content string
	OK      bool
}

// ToAPI : format message role=tool attendu par les API OpenAI-compatibles.
func (r ToolResult) ToAPI() session.Message {
	return session.Message{Role: "tool", Content: session.S(r.Content), ToolCallID: r.CallID}
}

// Context : contexte partage entre l'agent, les outils et l'interface.
type Context struct {
	Policy         *security.Policy
	Root           string
	Todos          []map[string]any
	Propositions   []Proposition
	ConfirmHandler func(Proposition) bool
}

// AskConfirmation : demande la confirmation via le handler installe par l'UI.
func (c *Context) AskConfirmation(p Proposition) bool {
	if c.ConfirmHandler == nil {
		return false // sans interface : on n'ecrit jamais
	}
	return c.ConfirmHandler(p)
}

// Tool : definition d'un outil expose au modele.
type Tool interface {
	Name() string
	Category() string
	Schema() map[string]any
	Run(call ToolCall, ctx *Context) (string, error)
}

// ExecLog : journal d'une execution d'outil.
type ExecLog struct {
	Name   string `json:"name"`
	Status string `json:"status"`
	MS     int64  `json:"ms"`
	Error  string `json:"error,omitempty"`
}

// Toolbox : registre des outils disponibles pour la session.
type Toolbox struct {
	Ctx      *Context
	tools    map[string]Tool
	executed []ExecLog
}

// Register : ajoute un outil au registre.
func (b *Toolbox) Register(t Tool) { b.tools[t.Name()] = t }

// Names : noms des outils enregistres.
func (b *Toolbox) Names() []string {
	out := make([]string, 0, len(b.tools))
	for n := range b.tools {
		out = append(out, n)
	}
	sort.Strings(out)
	return out
}

// Schemas : schemas JSON de tous les outils, envoys au fournisseur.
func (b *Toolbox) Schemas() []map[string]any {
	names := b.Names()
	out := make([]map[string]any, 0, len(names))
	for _, n := range names {
		out = append(out, b.tools[n].Schema())
	}
	return out
}

// Executed : journal des executions (copie defensive).
func (b *Toolbox) Executed() []ExecLog { return append([]ExecLog(nil), b.executed...) }

// Execute : execute un appel d'outil et journalise le resultat.
func (b *Toolbox) Execute(call ToolCall) ToolResult {
	tool, ok := b.tools[call.Name]
	if !ok {
		return ToolResult{call.ID, "outil inconnu : " + call.Name, false}
	}
	start := time.Now()
	content, err := tool.Run(call, b.Ctx)
	ms := time.Since(start).Milliseconds()
	if err != nil {
		b.executed = append(b.executed, ExecLog{call.Name, "error", ms, err.Error()})
		return ToolResult{call.ID, "erreur : " + err.Error(), false}
	}
	b.executed = append(b.executed, ExecLog{call.Name, "ok", ms, ""})
	return ToolResult{call.ID, Truncate(content, MaxOutputChars), true}
}

// ---- helpers partages (fideles au Python) ----

func readText(path string) (string, error) {
	data, err := os.ReadFile(path)
	if err != nil {
		return "", err
	}
	s := string(data)
	if !utf8Valid(s) {
		// fallback latin-1 : chaque octet devient un caractere
		var b strings.Builder
		for _, c := range data {
			b.WriteRune(rune(c))
		}
		return b.String(), nil
	}
	return s, nil
}

func utf8Valid(s string) bool {
	for _, r := range s {
		if r == 0xFFFD {
			return false
		}
	}
	return true
}

func writeText(path, content string) error {
	if err := os.MkdirAll(filepath.Dir(path), 0o755); err != nil {
		return err
	}
	// newline="\n" : pas de conversion CRLF
	return os.WriteFile(path, []byte(strings.ReplaceAll(content, "\r\n", "\n")), 0o644)
}

func jsonArgs(call ToolCall, required ...string) (map[string]any, error) {
	missing := []string{}
	for _, k := range required {
		if _, ok := call.Arguments[k]; !ok {
			missing = append(missing, k)
		}
	}
	if len(missing) > 0 {
		return nil, fmt.Errorf("arguments manquants : %s", strings.Join(missing, ", "))
	}
	return call.Arguments, nil
}

func argStr(args map[string]any, key string) string {
	if v, ok := args[key].(string); ok {
		return v
	}
	return ""
}

func argInt(args map[string]any, key string, def int) int {
	if v, ok := args[key].(float64); ok {
		return int(v)
	}
	return def
}

// fnSchema : schema JSON d'un outil au format function calling.
func fnSchema(name, description string, properties map[string]any, required []string) map[string]any {
	return map[string]any{
		"type": "function",
		"function": map[string]any{
			"name":        name,
			"description": description,
			"parameters": map[string]any{
				"type":       "object",
				"properties": properties,
				"required":   required,
			},
		},
	}
}

func propStr(desc string) map[string]any {
	return map[string]any{"type": "string", "description": desc}
}

func propInt(desc string) map[string]any {
	return map[string]any{"type": "integer", "description": desc}
}

// ---- outils : lecture ----

// ReadFileTool : lit un fichier texte du projet.
type ReadFileTool struct{}

func (ReadFileTool) Name() string     { return "read_file" }
func (ReadFileTool) Category() string { return "read" }
func (ReadFileTool) Schema() map[string]any {
	return fnSchema("read_file",
		"Lit un fichier texte du projet et renvoie son contenu. "+
			"Utilise cet outil avant de modifier un fichier.",
		map[string]any{
			"path":   propStr("chemin relatif a la racine du projet"),
			"offset": propInt("ligne de debut (1-based), optionnel"),
			"limit":  propInt("nombre de lignes a lire, optionnel"),
		}, []string{"path"})
}

func (ReadFileTool) Run(call ToolCall, ctx *Context) (string, error) {
	args, err := jsonArgs(call, "path")
	if err != nil {
		return "", err
	}
	raw := argStr(args, "path")
	path, err := ctx.Policy.ResolveRead(raw)
	if err != nil {
		return "", err
	}
	st, err := os.Stat(path)
	if errors.Is(err, os.ErrNotExist) {
		return fmt.Sprintf("fichier introuvable : %s", raw), nil
	}
	if err != nil {
		return "", err
	}
	if st.Size() > MaxFileBytes {
		return fmt.Sprintf("fichier trop volumineux (%d octets)", st.Size()), nil
	}
	if st.IsDir() {
		return fmt.Sprintf("%s est un repertoire, pas un fichier", raw), nil
	}
	text, err := readText(path)
	if err != nil {
		return "", err
	}
	lines := strings.Split(text, "\n")
	if n := len(lines); n > 0 && lines[n-1] == "" {
		lines = lines[:n-1]
	}
	offset := argInt(args, "offset", 1)
	if offset < 1 {
		offset = 1
	}
	limit := argInt(args, "limit", 0)
	if limit == 0 {
		limit = len(lines)
	}
	end := offset - 1 + limit
	if end > len(lines) {
		end = len(lines)
	}
	var numbered strings.Builder
	for i := offset - 1; i < end; i++ {
		fmt.Fprintf(&numbered, "%4d | %s\n", i+1, lines[i])
	}
	header := fmt.Sprintf("fichier : %s (%d lignes)\n", raw, len(lines))
	return header + numbered.String(), nil
}

// ListDirTool : liste le contenu d'un repertoire du projet.
type ListDirTool struct{}

func (ListDirTool) Name() string     { return "list_dir" }
func (ListDirTool) Category() string { return "read" }
func (ListDirTool) Schema() map[string]any {
	return fnSchema("list_dir", "Liste le contenu d'un repertoire du projet.",
		map[string]any{"path": propStr("chemin relatif, racine par defaut")}, nil)
}

func (ListDirTool) Run(call ToolCall, ctx *Context) (string, error) {
	raw := argStr(call.Arguments, "path")
	if raw == "" {
		raw = "."
	}
	path, err := ctx.Policy.ResolveRead(raw)
	if err != nil {
		return "", err
	}
	st, err := os.Stat(path)
	if errors.Is(err, os.ErrNotExist) {
		return fmt.Sprintf("repertoire introuvable : %s", raw), nil
	}
	if err != nil {
		return "", err
	}
	if !st.IsDir() {
		return fmt.Sprintf("%s n'est pas un repertoire", raw), nil
	}
	entries, err := os.ReadDir(path)
	if err != nil {
		return "", err
	}
	type row struct{ isFile bool; name string }
	rows := make([]row, 0, len(entries))
	for _, e := range entries {
		rows = append(rows, row{!e.IsDir(), e.Name()})
	}
	sort.Slice(rows, func(i, j int) bool {
		if rows[i].isFile != rows[j].isFile {
			return !rows[i].isFile // repertoires en premier
		}
		return strings.ToLower(rows[i].name) < strings.ToLower(rows[j].name)
	})
	var lines []string
	for i, r := range rows {
		if i >= 200 {
			break
		}
		if r.isFile {
			size := int64(0)
			if st, err := os.Stat(filepath.Join(path, r.name)); err == nil {
				size = st.Size()
			}
			lines = append(lines, fmt.Sprintf("F %s (%d o)", r.name, size))
		} else {
			lines = append(lines, "D "+r.name)
		}
	}
	if len(lines) == 0 {
		return "(repertoire vide)", nil
	}
	return strings.Join(lines, "\n"), nil
}

// SearchInFilesTool : recherche une sous-chaine dans le projet.
type SearchInFilesTool struct{}

func (SearchInFilesTool) Name() string     { return "search_in_files" }
func (SearchInFilesTool) Category() string { return "read" }
func (SearchInFilesTool) Schema() map[string]any {
	return fnSchema("search_in_files",
		"Recherche une sous-chaine dans les fichiers texte du projet "+
			"(insensible a la casse) et renvoie fichier:ligne pour chaque concordance.",
		map[string]any{
			"query": propStr(""),
			"glob":  propStr("filtre de noms, ex *.py"),
		}, []string{"query"})
}

func (SearchInFilesTool) Run(call ToolCall, ctx *Context) (string, error) {
	args, err := jsonArgs(call, "query")
	if err != nil {
		return "", err
	}
	query := strings.ToLower(argStr(args, "query"))
	glob := argStr(args, "glob")
	if glob == "" {
		glob = "*"
	}
	var hits []string
	err = filepath.WalkDir(ctx.Root, func(path string, d os.DirEntry, walkErr error) error {
		if walkErr != nil {
			return nil
		}
		if d.IsDir() {
			return nil
		}
		if !globMatch(glob, d.Name()) {
			return nil
		}
		rel, relErr := filepath.Rel(ctx.Root, path)
		if relErr != nil {
			return nil
		}
		st, statErr := d.Info()
		if statErr != nil || st.Size() > MaxFileBytes {
			return nil
		}
		text, readErr := readText(path)
		if readErr != nil {
			return nil
		}
		for i, line := range strings.Split(text, "\n") {
			if strings.Contains(strings.ToLower(line), query) {
				trimmed := strings.TrimSpace(line)
				if len(trimmed) > 160 {
					trimmed = trimmed[:160]
				}
				hits = append(hits, fmt.Sprintf("%s:%d: %s",
					filepath.ToSlash(rel), i+1, trimmed))
				if len(hits) >= MaxSearchHits {
					return filepath.SkipAll
				}
			}
		}
		return nil
	})
	if err != nil {
		return "", err
	}
	if len(hits) == 0 {
		return fmt.Sprintf("aucune concordance pour : %s", argStr(args, "query")), nil
	}
	if len(hits) >= MaxSearchHits {
		return strings.Join(hits, "\n") + "\n... (limite de 50 concordances atteinte)", nil
	}
	return strings.Join(hits, "\n"), nil
}

// globMatch : filtre de noms simple (*.py, *.ts, *).
func globMatch(pattern, name string) bool {
	ok, err := filepath.Match(pattern, name)
	if err != nil {
		return false
	}
	return ok || pattern == "*"
}

// ---- outils : ecriture ----

// WriteFileTool : cree ou remplace un fichier (confirmation avec diff).
type WriteFileTool struct{}

func (WriteFileTool) Name() string     { return "write_file" }
func (WriteFileTool) Category() string { return "write" }
func (WriteFileTool) Schema() map[string]any {
	return fnSchema("write_file",
		" cree ou remplace un fichier avec le contenu integral fourni. "+
			"Une confirmation avec diff est demandee avant l'application.",
		map[string]any{"path": propStr(""), "content": propStr("")},
		[]string{"path", "content"})
}

func (WriteFileTool) Run(call ToolCall, ctx *Context) (string, error) {
	args, err := jsonArgs(call, "path", "content")
	if err != nil {
		return "", err
	}
	raw := argStr(args, "path")
	path, err := ctx.Policy.ResolveWrite(raw)
	if err != nil {
		return "", err
	}
	old := ""
	if data, readErr := os.ReadFile(path); readErr == nil {
		old = string(data)
	} else if utf8Valid(string(data)) {
		old = string(data)
	}
	kind := "edit"
	if _, statErr := os.Stat(path); errors.Is(statErr, os.ErrNotExist) {
		kind = "create"
	}
	newContent := argStr(args, "content")
	prop := Proposition{
		Path:       path,
		NewContent: &newContent,
		OldContent: &old,
		Kind:       kind,
		Summary:    fmt.Sprintf("ecriture de %s", raw),
	}
	if ctx.Policy.RequiresConfirmation("write") {
		if !ctx.AskConfirmation(prop) {
			return "ecriture annulee par l'utilisateur", nil
		}
	}
	if err := writeText(path, newContent); err != nil {
		return "", err
	}
	verb := "mis a jour"
	if kind == "create" {
		verb = "cree"
	}
	nbLines := len(strings.Split(newContent, "\n"))
	return fmt.Sprintf("fichier %s : %s (%d lignes)", verb, raw, nbLines), nil
}

// EditFileTool : remplace des lignes precises d'un fichier.
type EditFileTool struct{}

func (EditFileTool) Name() string     { return "edit_file" }
func (EditFileTool) Category() string { return "write" }
func (EditFileTool) Schema() map[string]any {
	return fnSchema("edit_file",
		"Remplace des lignes precises d'un fichier entre old_text et "+
			"new_text. Le texte old_text doit exister exactement et une seule fois.",
		map[string]any{
			"path": propStr(""), "old_text": propStr(""), "new_text": propStr(""),
		}, []string{"path", "old_text", "new_text"})
}

func (EditFileTool) Run(call ToolCall, ctx *Context) (string, error) {
	args, err := jsonArgs(call, "path", "old_text", "new_text")
	if err != nil {
		return "", err
	}
	raw := argStr(args, "path")
	path, err := ctx.Policy.ResolveWrite(raw)
	if err != nil {
		return "", err
	}
	if _, statErr := os.Stat(path); errors.Is(statErr, os.ErrNotExist) {
		return fmt.Sprintf("fichier introuvable : %s", raw), nil
	}
	text, err := readText(path)
	if err != nil {
		return "", err
	}
	oldText, newText := argStr(args, "old_text"), argStr(args, "new_text")
	occurrences := strings.Count(text, oldText)
	if occurrences == 0 {
		return "old_text introuvable dans le fichier", nil
	}
	if occurrences > 1 {
		return fmt.Sprintf("old_text present %d fois, edition ambigue", occurrences), nil
	}
	newContent := strings.Replace(text, oldText, newText, 1)
	edited := text
	prop := Proposition{
		Path:       path,
		NewContent: &newContent,
		OldContent: &edited,
		Kind:       "edit",
		Summary:    fmt.Sprintf("edition de %s", raw),
	}
	if ctx.Policy.RequiresConfirmation("write") {
		if !ctx.AskConfirmation(prop) {
			return "edition annulee par l'utilisateur", nil
		}
	}
	if err := writeText(path, newContent); err != nil {
		return "", err
	}
	return "edition appliquee : " + raw, nil
}

// ---- outils : shell ----

// RunCommandTool : execute une commande shell dans le projet.
type RunCommandTool struct {
	// Executor laisse en champ pour l'injecter dans les tests.
	Executor func(dir, command string, timeoutSec int) (out string, code int, err error)
}

func (RunCommandTool) Name() string     { return "run_command" }
func (RunCommandTool) Category() string { return "shell" }
func (RunCommandTool) Schema() map[string]any {
	return fnSchema("run_command",
		"Execute une commande shell dans le repertoire du projet et renvoie "+
			"la sortie. Reserve aux taches utiles : tests, builds, git. "+
			"Toute commande sensible est refusee.",
		map[string]any{
			"command": propStr(""),
			"timeout": propInt("delai en secondes, 60 par defaut"),
		}, []string{"command"})
}

func (t RunCommandTool) Run(call ToolCall, ctx *Context) (string, error) {
	args, err := jsonArgs(call, "command")
	if err != nil {
		return "", err
	}
	command := argStr(args, "command")
	if err := ctx.Policy.CheckCommand(command); err != nil {
		return "", err
	}
	if ctx.Policy.RequiresConfirmation("shell") {
		fake := Proposition{
			Path: ctx.Root, NewContent: nil, OldContent: nil,
			Kind: "command", Summary: command,
		}
		if !ctx.AskConfirmation(fake) {
			return "commande annulee par l'utilisateur", nil
		}
	}
	timeout := argInt(args, "timeout", 60)
	if timeout > 300 {
		timeout = 300
	}
	exec := t.Executor
	if exec == nil {
		exec = defaultExecutor
	}
	out, code, err := exec(ctx.Root, command, timeout)
	if err != nil {
		if errors.Is(err, os.ErrDeadlineExceeded) || strings.Contains(err.Error(), "timeout") {
			return fmt.Sprintf("commande interrompue apres %d s", timeout), nil
		}
		return "", err
	}
	return strings.TrimSpace(out) + "\n" + fmt.Sprintf("code de retour : %d", code), nil
}

// ---- outils : todos ----

// UpdateTodosTool : met a jour la liste de taches visible par l'utilisateur.
type UpdateTodosTool struct{}

func (UpdateTodosTool) Name() string     { return "update_todos" }
func (UpdateTodosTool) Category() string { return "read" }
func (UpdateTodosTool) Schema() map[string]any {
	itemProps := map[string]any{
		"type": "object",
		"properties": map[string]any{
			"text":  propStr(""),
			"done":  map[string]any{"type": "boolean"},
			"active": map[string]any{"type": "boolean"},
		},
		"required": []string{"text"},
	}
	return fnSchema("update_todos",
		"Met a jour la liste de taches visible par l'utilisateur. Remplace "+
			"la liste entiere a chaque appel.",
		map[string]any{
			"todos": map[string]any{
				"type":  "array",
				"items": itemProps,
			},
		}, []string{"todos"})
}

func (UpdateTodosTool) Run(call ToolCall, ctx *Context) (string, error) {
	args, err := jsonArgs(call, "todos")
	if err != nil {
		return "", err
	}
	rawList, ok := args["todos"].([]any)
	if !ok {
		return "todos doit etre une liste", nil
	}
	ctx.Todos = nil
	for _, item := range rawList {
		m, ok := item.(map[string]any)
		if !ok {
			continue
		}
		todo := map[string]any{
			"text":   "",
			"done":   false,
			"active": false,
		}
		if s, ok := m["text"].(string); ok {
			todo["text"] = s
		}
		if b, ok := m["done"].(bool); ok {
			todo["done"] = b
		}
		if b, ok := m["active"].(bool); ok {
			todo["active"] = b
		}
		ctx.Todos = append(ctx.Todos, todo)
	}
	return fmt.Sprintf("%d taches enregistrees", len(ctx.Todos)), nil
}

// ---- construction ----

// BuildToolbox : instancie la boite a outils standard avec son contexte.
func BuildToolbox(ctx *Context) *Toolbox {
	box := &Toolbox{Ctx: ctx, tools: map[string]Tool{}}
	box.Register(ReadFileTool{})
	box.Register(WriteFileTool{})
	box.Register(EditFileTool{})
	box.Register(ListDirTool{})
	box.Register(SearchInFilesTool{})
	box.Register(RunCommandTool{})
	box.Register(UpdateTodosTool{})
	return box
}

// ParseToolCallPayload : construit un ToolCall depuis le format API
// OpenAI-compatible (fidele a ToolCall.from_api du Python).
func ParseToolCallPayload(payload map[string]any) ToolCall {
	tc := ToolCall{ID: "", Name: "", Arguments: map[string]any{}}
	if s, ok := payload["id"].(string); ok {
		tc.ID = s
	}
	if fn, ok := payload["function"].(map[string]any); ok {
		if s, ok := fn["name"].(string); ok {
			tc.Name = s
		}
		switch raw := fn["arguments"].(type) {
		case string:
			if strings.TrimSpace(raw) != "" {
				var m map[string]any
				if json.Unmarshal([]byte(raw), &m) == nil {
					tc.Arguments = m
				} else {
					// arguments non JSON : conserves bruts comme le Python
					tc.Arguments = map[string]any{"_raw": raw}
				}
			}
		case map[string]any:
			tc.Arguments = raw
		}
	}
	return tc
}

// ToAssistantMsg : appel d'outil formate pour le message assistant.
func (c ToolCall) ToAssistantMsg() session.ToolCallMsg {
	args, _ := json.Marshal(c.Arguments)
	return session.ToolCallMsg{
		ID:   c.ID,
		Type: "function",
		Function: session.FnSpec{Name: c.Name, Arguments: string(args)},
	}
}
