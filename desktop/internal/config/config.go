// Package config : configuration utilisateur persistee.
//
// Fidele au module Python zagent/core/config.py : memes fournisseurs,
// memes modeles, memes valeurs par defaut, memes cles d'environnement.
// Le fichier vit dans %APPDATA%/zagent/config.json sous Windows (ou
// ~/.config/zagent/ ailleurs). Les secrets ne sont jamais ecrits dans
// le fichier : ils viennent des variables d'environnement ou du fichier
// de cles local.
package config

import (
	"encoding/json"
	"os"
	"path/filepath"
	"runtime"
)

// EnvKeys : variable d'environnement attendue par fournisseur.
var EnvKeys = map[string]string{
	"zai":        "ZAI_API_KEY",
	"openrouter": "OPENROUTER_API_KEY",
	"groq":       "GROQ_API_KEY",
	"nvidia":     "NVIDIA_API_KEY",
}

// Model : un modele propose par un fournisseur.
type Model struct {
	ID    string `json:"id"`
	Label string `json:"label"`
}

// ProviderInfo : description d'un fournisseur d'IA.
type ProviderInfo struct {
	Label        string  `json:"label"`
	BaseURL      string  `json:"base_url"`
	DefaultModel string  `json:"default_model"`
	Models       []Model `json:"models"`
}

// Providers : catalogue des fournisseurs supportes (identique au Python).
var Providers = map[string]ProviderInfo{
	"zai": {
		Label:        "z.ai (GLM)",
		BaseURL:      "https://api.z.ai/api/paas/v4",
		DefaultModel: "glm-4.7",
		Models: []Model{
			{ID: "glm-4.7", Label: "GLM-4.7 (equilibre)"},
			{ID: "glm-4.7-flash", Label: "GLM-4.7 Flash (rapide)"},
		},
	},
	"openrouter": {
		Label:        "OpenRouter",
		BaseURL:      "https://openrouter.ai/api/v1",
		DefaultModel: "anthropic/claude-sonnet-4",
		Models: []Model{
			{ID: "anthropic/claude-sonnet-4", Label: "Claude Sonnet 4"},
			{ID: "openai/gpt-4o-mini", Label: "GPT-4o mini"},
			{ID: "z-ai/glm-4.6", Label: "GLM-4.6"},
		},
	},
	"groq": {
		Label:        "Groq",
		BaseURL:      "https://api.groq.com/openai/v1",
		DefaultModel: "llama-3.3-70b-versatile",
		Models: []Model{
			{ID: "llama-3.3-70b-versatile", Label: "Llama 3.3 70B"},
		},
	},
	"nvidia": {
		Label:        "NVIDIA NIM",
		BaseURL:      "https://integrate.api.nvidia.com/v1",
		DefaultModel: "meta/llama-3.3-70b-instruct",
		Models: []Model{
			{ID: "meta/llama-3.3-70b-instruct", Label: "Llama 3.3 70B"},
		},
	},
}

// Config : configuration utilisateur persistee (meme champs que Python).
type Config struct {
	Provider   string            `json:"provider"`
	Model      string            `json:"model"`
	Temperature float64          `json:"temperature"`
	MaxHops    int               `json:"max_hops"`
	ReadMode   string            `json:"read_mode"`
	WriteMode  string            `json:"write_mode"`
	ShellMode  string            `json:"shell_mode"`
	HistoryDir string            `json:"history_dir"`
	Keys       map[string]string `json:"-"` // jamais serialise
}

// Default : valeurs identiques aux defauts Python.
func Default() Config {
	return Config{
		Provider:    "zai",
		Model:        "glm-4.7",
		Temperature:  0.3,
		MaxHops:      12,
		ReadMode:     "auto",
		WriteMode:    "confirm",
		ShellMode:    "confirm",
		HistoryDir:   "",
		Keys:         map[string]string{},
	}
}

// Dir : repertoire de configuration selon l'OS.
func Dir() string {
	if runtime.GOOS == "windows" {
		base := os.Getenv("APPDATA")
		if base == "" {
			home, _ := os.UserHomeDir()
			base = filepath.Join(home, "AppData", "Roaming")
		}
		return filepath.Join(base, "zagent")
	}
	home, _ := os.UserHomeDir()
	return filepath.Join(home, ".config", "zagent")
}

// Path : chemin complet du fichier de configuration.
func Path() string { return filepath.Join(Dir(), "config.json") }

// HistoryRoot : repertoire des sessions.
func (c Config) HistoryRoot() string {
	if c.HistoryDir != "" {
		return c.HistoryDir
	}
	return filepath.Join(Dir(), "sessions")
}

// APIKey : cle d'un fournisseur : env d'abord, puis fichier.
func (c Config) APIKey(provider string) string {
	if provider == "" {
		provider = c.Provider
	}
	if env, ok := EnvKeys[provider]; ok && env != "" {
		if v := os.Getenv(env); v != "" {
			return v
		}
	}
	if c.Keys != nil {
		return c.Keys[provider]
	}
	return ""
}

// BaseURL : URL de base du fournisseur courant.
func (c Config) BaseURL() (string, error) {
	info, ok := Providers[c.Provider]
	if !ok {
		return "", &UnknownProviderError{Provider: c.Provider}
	}
	return info.BaseURL, nil
}

// ModelList : modeles du fournisseur courant.
func (c Config) ModelList() []Model {
	if info, ok := Providers[c.Provider]; ok {
		return info.Models
	}
	return nil
}

// ToMap : representation JSON-friendly sans secrets.
func (c Config) ToMap() map[string]any {
	return map[string]any{
		"provider":    c.Provider,
		"model":       c.Model,
		"temperature": c.Temperature,
		"max_hops":    c.MaxHops,
		"read_mode":   c.ReadMode,
		"write_mode":  c.WriteMode,
		"shell_mode":  c.ShellMode,
		"history_dir": c.HistoryDir,
	}
}

// UnknownProviderError : fournisseur inconnu.
type UnknownProviderError struct{ Provider string }

func (e *UnknownProviderError) Error() string {
	return "fournisseur inconnu : " + e.Provider
}

// Load : charge la configuration depuis le fichier, sinon defauts.
// Un fichier corrompu ou un JSON invalide retombe sur les defauts,
// exactement comme load_config() en Python.
func Load() Config {
	path := Path()
	data, err := os.ReadFile(path)
	if err != nil {
		return Default()
	}
	var m map[string]any
	if err := json.Unmarshal(data, &m); err != nil {
		return Default()
	}
	cfg := Default()
	applyMap(&cfg, m)
	// section "keys" eventuelle (fichier local de cles, non standard)
	if raw, ok := m["keys"].(map[string]any); ok {
		for k, v := range raw {
			if s, ok := v.(string); ok {
				cfg.Keys[k] = s
			}
		}
	}
	return cfg
}

func applyMap(cfg *Config, m map[string]any) {
	if v, ok := m["provider"].(string); ok && v != "" {
		cfg.Provider = v
	}
	if v, ok := m["model"].(string); ok && v != "" {
		cfg.Model = v
	}
	if v, ok := m["temperature"].(float64); ok {
		cfg.Temperature = v
	}
	if v, ok := m["max_hops"].(float64); ok {
		cfg.MaxHops = int(v)
	}
	for key, dst := range map[string]*string{
		"read_mode":   &cfg.ReadMode,
		"write_mode":  &cfg.WriteMode,
		"shell_mode":  &cfg.ShellMode,
		"history_dir": &cfg.HistoryDir,
	} {
		if v, ok := m[key].(string); ok {
			*dst = v
		}
	}
}

// Save : persiste la configuration (sans les secrets).
func Save(cfg Config) error {
	data, err := json.MarshalIndent(cfg.ToMap(), "", "  ")
	if err != nil {
		return err
	}
	if err := os.MkdirAll(Dir(), 0o700); err != nil {
		return err
	}
	return os.WriteFile(Path(), append(data, '\n'), 0o600)
}

// SaveKey : enregistre une cle API dans le fichier de cles local.
// Fidele au comportement "zagent key" : la cle vit a cote de config.json
// dans keys.json (jamais dans config.json lui-meme).
func SaveKey(provider, key string) error {
	path := filepath.Join(Dir(), "keys.json")
	keys := map[string]string{}
	if data, err := os.ReadFile(path); err == nil {
		var m map[string]string
		if json.Unmarshal(data, &m) == nil {
			keys = m
		}
	}
	keys[provider] = key
	data, err := json.MarshalIndent(keys, "", "  ")
	if err != nil {
		return err
	}
	if err := os.MkdirAll(Dir(), 0o700); err != nil {
		return err
	}
	return os.WriteFile(path, append(data, '\n'), 0o600)
}
