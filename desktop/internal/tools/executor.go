// Execution par defaut de la commande shell : cmd sous Windows,
// sh ailleurs (comme subprocess.run(shell=True) du Python).
package tools

import (
	"os"
	"os/exec"
	"runtime"
	"strings"
	"time"
)

func defaultExecutor(dir, command string, timeoutSec int) (string, int, error) {
	var cmd *exec.Cmd
	if runtime.GOOS == "windows" {
		cmd = exec.Command("cmd", "/C", command)
	} else {
		cmd = exec.Command("sh", "-c", command)
	}
	cmd.Dir = dir
	if timeoutSec <= 0 {
		timeoutSec = 60
	}
	timer := time.AfterFunc(time.Duration(timeoutSec)*time.Second, func() {
		if cmd.Process != nil {
			_ = cmd.Process.Kill()
		}
	})
	defer timer.Stop()
	var out strings.Builder
	cmd.Stdout = &out
	cmd.Stderr = &out
	err := cmd.Run()
	code := 0
	if err != nil {
		if exitErr, ok := err.(*exec.ExitError); ok {
			code = exitErr.ExitCode()
			err = nil // code de retour non nul = resultat, pas erreur
		} else if strings.Contains(err.Error(), "killed") {
			err = os.ErrDeadlineExceeded
		}
	}
	return out.String(), code, err
}
