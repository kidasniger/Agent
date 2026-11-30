//go:build !windows

// Variante non-Windows du point d'entree desktop : sert l'UI dans le
// navigateur par defaut (les tests et le developpement se font hors
// Windows ; la fenetre native n'existe que sur Windows).
package main

import (
	"fmt"
	"os/exec"
	"runtime"
)

func main() {
	url := startServer()
	fmt.Println("ZAgent (mode non-Windows) : UI disponible sur", url)
	switch runtime.GOOS {
	case "darwin":
		_ = exec.Command("open", url).Start()
	case "linux":
		_ = exec.Command("xdg-open", url).Start()
	}
	select {} // le serveur tourne jusqu'a interruption
}
