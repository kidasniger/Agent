// Point d'entree desktop : fenetre native WebView2 chargeant l'UI embarquee
// servie par le bridge HTTP local. Le runtime WebView2 (Edge) est
// preinstalle sur Windows 10/11 ; s'il manque, l'execution echoue avec un
// message clair. webview.New etant compile en amont par GOOS=windows,
// ce fichier est construit uniquement pour Windows (voir main_windows.go
// et main_dev.go) : ce point d'entree de sert que de racine commune.
package main

import (
	"fmt"
	"os"
	"path/filepath"

	"zagent/desktop/internal/agent"
	"zagent/desktop/internal/bridge"
	"zagent/desktop/internal/config"
)

// version : version du logiciel (alignee sur pyproject de la CLI).
const version = "1.0.0"

// rootDir : dossier du projet ouvert dans l'agent (ZAGENT_ROOT ou courant).
func rootDir() string {
	if root := os.Getenv("ZAGENT_ROOT"); root != "" {
		return root
	}
	cwd, err := os.Getwd()
	if err != nil {
		fmt.Fprintln(os.Stderr, "repertoire de travail illisible :", err)
		os.Exit(1)
	}
	return cwd
}

// startServer : prepare l'agent et le pont HTTP, retourne l'URL de l'UI.
func startServer() string {
	root := rootDir()
	if _, err := os.Stat(root); err != nil {
		fmt.Fprintln(os.Stderr, "repertoire introuvable :", root)
		os.Exit(1)
	}
	if abs, err := filepath.Abs(root); err == nil {
		root = abs
	}
	cfg := config.Load()
	a := agent.New(cfg, root, nil, "")
	srv := bridge.New(a, version)
	url, err := srv.Start()
	if err != nil {
		fmt.Fprintln(os.Stderr, "serveur local impossible :", err)
		os.Exit(1)
	}
	return url
}
