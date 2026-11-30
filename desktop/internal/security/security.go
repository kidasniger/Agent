// Package security : garde-fous de securite (fidele au module Python
// zagent/core/security.py) : chemins, commandes, confirmations.
package security

import (
	"fmt"
	"path/filepath"
	"regexp"
	"runtime"
	"strings"
)

// ForbiddenDirNames : repertoires a ne jamais modifier ni traverser.
var ForbiddenDirNames = map[string]bool{
	"node_modules": true, ".git": true, "__pycache__": true,
	".venv": true, "venv": true,
	"windows": true, "system32": true, "sysvol": true,
}

// ForbiddenCommands : binaires systeme sensibles sous Windows.
var ForbiddenCommands = map[string]bool{
	"format": true, "diskpart": true, "reg": true, "regedit": true,
	"bcdedit": true, "vssadmin": true, "shutdown": true, "taskkill": true,
	"netsh": true, "cipher": true, "takeown": true, "icacls": true,
	"del": true, "rd": true, "rmdir": true, "erase": true, "mklink": true,
}

// SecurityError : violation d'une regle de securite.
type SecurityError struct{ Msg string }

func (e *SecurityError) Error() string { return e.Msg }

func secErrf(format string, args ...any) error {
	return &SecurityError{Msg: fmt.Sprintf(format, args...)}
}

// Policy : politique de securite appliquee a chaque appel d'outil.
//
// modes possibles par categorie : "auto", "confirm", "deny".
type Policy struct {
	Root               string
	modes              map[string]string
	forbiddenDirs      map[string]bool
	forbiddenCommands  map[string]bool
}

// New : construit la politique pour une racine donnee.
func New(root string, readMode, writeMode, shellMode string) *Policy {
	if readMode == "" {
		readMode = "auto"
	}
	if writeMode == "" {
		writeMode = "confirm"
	}
	if shellMode == "" {
		shellMode = "confirm"
	}
	abs, err := filepath.Abs(root)
	if err != nil {
		abs = root
	}
	return &Policy{
		Root:              abs,
		modes:             map[string]string{"read": readMode, "write": writeMode, "shell": shellMode},
		forbiddenDirs:     ForbiddenDirNames,
		forbiddenCommands: ForbiddenCommands,
	}
}

// resolve : resout un chemin cible et verifie qu'il reste dans la racine.
func (p *Policy) resolve(target string) (string, error) {
	if !filepath.IsAbs(target) {
		target = filepath.Join(p.Root, target)
	}
	resolved, err := filepath.Abs(filepath.Clean(target))
	if err != nil {
		return "", secErrf("chemin non resoluble : %s", target)
	}
	inside := strings.HasPrefix(resolved, p.Root)
	if runtime.GOOS == "windows" {
		// insensible a la casse sous Windows : comparaison en minuscules
		inside = strings.HasPrefix(strings.ToLower(resolved), strings.ToLower(p.Root))
	}
	if !inside {
		return "", secErrf(
			"chemin hors de la racine autorisee : %s (racine = %s)", target, p.Root,
		)
	}
	return resolved, nil
}

// ResolveRead : chemin autorise en lecture, ou SecurityError.
func (p *Policy) ResolveRead(target string) (string, error) {
	resolved, err := p.resolve(target)
	if err != nil {
		return "", err
	}
	if p.touchesForbiddenDir(resolved) {
		return "", secErrf("lecture refusee : %s traverse un repertoire protege", resolved)
	}
	return resolved, nil
}

// ResolveWrite : chemin autorise en ecriture, ou SecurityError.
func (p *Policy) ResolveWrite(target string) (string, error) {
	resolved, err := p.resolve(target)
	if err != nil {
		return "", err
	}
	if p.touchesForbiddenDir(resolved) {
		return "", secErrf("ecriture refusee : %s traverse un repertoire protege", resolved)
	}
	return resolved, nil
}

func (p *Policy) touchesForbiddenDir(resolved string) bool {
	// les parties du chemin (dossier par dossier), en minuscules
	steps := splitPathSteps(resolved)
	for _, s := range steps {
		if p.forbiddenDirs[strings.ToLower(s)] {
			return true
		}
	}
	return false
}

// splitPathSteps : decompose un chemin absolu en elements individuels.
func splitPathSteps(p string) []string {
	var out []string
	cur := filepath.Clean(p)
	for {
		parent := filepath.Dir(cur)
		if parent == cur {
			out = append(out, cur) // racine du systeme de fichiers
			break
		}
		out = append(out, filepath.Base(cur))
		if parent == "." || parent == "/" || parent == string(filepath.Separator) {
			break
		}
		if filepath.VolumeName(parent) == parent { // ex "C:" sous Windows
			out = append(out, parent)
			break
		}
		cur = parent
	}
	return out
}

// RequiresConfirmation : true si la categorie exige une confirmation.
func (p *Policy) RequiresConfirmation(category string) bool {
	m, ok := p.modes[category]
	if !ok {
		return false
	}
	return m == "confirm"
}

// Mode : mode courant de la categorie donnee.
func (p *Policy) Mode(category string) string { return p.modes[category] }

// SetMode : change le mode d'une categorie.
func (p *Policy) SetMode(category, mode string) error {
	if mode != "auto" && mode != "confirm" && mode != "deny" {
		return fmt.Errorf("mode inconnu : %s", mode)
	}
	if category != "read" && category != "write" && category != "shell" {
		return fmt.Errorf("categorie inconnue : %s", category)
	}
	p.modes[category] = mode
	return nil
}

var (
	headSplitRe    = regexp.MustCompile(`\s+`)
	encodedRe      = regexp.MustCompile(`(?i)-encodedcommand`)
	removeItemRe   = regexp.MustCompile(`(?i)\bremove-item\b|\brm\s+-rf\s+/`)
)

// CheckCommand : valide une commande shell avant execution.
func (p *Policy) CheckCommand(command string) error {
	stripped := strings.TrimSpace(command)
	if stripped == "" {
		return secErrf("commande vide")
	}
	head := headSplitRe.Split(stripped, 2)[0]
	binary := strings.ToLower(filepath.Base(head))
	binary = strings.TrimSuffix(binary, ".exe")
	if p.forbiddenCommands[binary] {
		return secErrf("commande interdite : %s", head)
	}
	if binary == "powershell" || binary == "pwsh" || binary == "cmd" {
		// autorise en tant que lanceur seulement si la sous-commande est propre
		if encodedRe.MatchString(stripped) {
			return secErrf("powershell -encodedcommand interdit")
		}
	}
	if removeItemRe.MatchString(stripped) {
		return secErrf("suppression recursive de racine interdite")
	}
	return nil
}
