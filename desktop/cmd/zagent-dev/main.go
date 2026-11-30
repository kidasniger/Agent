// Point d'entree dev : sert l'UI sur http://127.0.0.1:PORT pour tester
// l'interface en navigateur (verification visuelle, integration continue)
// sans fenetre native. Le fournisseur reel est remplace par un mock
// deterministe si ZAGENT_MOCK=1, pour reproduire un tour complet avec
// appels d'outils sans cle API.
package main

import (
	"fmt"
	"os"

	"zagent/desktop/internal/agent"
	"zagent/desktop/internal/bridge"
	"zagent/desktop/internal/config"
	"zagent/desktop/internal/mock"
)

const version = "1.0.0-dev"

func main() {
	root := os.Getenv("ZAGENT_ROOT")
	if root == "" {
		cwd, _ := os.Getwd()
		root = cwd
	}
	cfg := config.Load()
	a := agent.New(cfg, root, nil, "")

	if os.Getenv("ZAGENT_MOCK") == "1" {
		a.SetClient(mock.NewChatter())
		fmt.Println("mode mock : reponses determinees sans reseau")
	}

	srv := bridge.New(a, version)
	url, err := srv.Start()
	if err != nil {
		fmt.Fprintln(os.Stderr, "serveur local impossible :", err)
		os.Exit(1)
	}
	fmt.Println("UI disponible sur", url)
	select {} // tourne jusqu'a interruption
}
