// Diff unifie lisible (fidele a tools/base.py:unified_diff et difflib).
package tools

import (
	"fmt"
	"strings"
)

// opcode : bloc elementaire du diff, a la maniere de difflib.get_opcodes.
type opcode struct {
	tag        string // "equal" | "replace" | "delete" | "insert"
	i1, i2     int    // plage dans a
	j1, j2     int    // plage dans b
}

// lcsOpcodes : blocs du diff entre a et b base sur LCS.
func lcsOpcodes(a, b []string) []opcode {
	m, n := len(a), len(b)
	lp := make([][]int, m+1)
	for i := range lp {
		lp[i] = make([]int, n+1)
	}
	for i := m - 1; i >= 0; i-- {
		for j := n - 1; j >= 0; j-- {
			if a[i] == b[j] {
				lp[i][j] = lp[i+1][j+1] + 1
			} else if lp[i+1][j] >= lp[i][j+1] {
				lp[i][j] = lp[i+1][j]
			} else {
				lp[i][j] = lp[i][j+1]
			}
		}
	}
	var ops []opcode
	i, j := 0, 0
	for i < m || j < n {
		if i < m && j < n && a[i] == b[j] {
			start := i
			for i < m && j < n && a[i] == b[j] {
				i++
				j++
			}
			ops = append(ops, opcode{"equal", start, i, start, j})
			continue
		}
		// bloc non-egal : s'etend jusqu'a la prochaine ligne commune
		i1, j1 := i, j
		for i < m && j < n && a[i] != b[j] {
			if lp[i+1][j] >= lp[i][j+1] {
				i++
			} else {
				j++
			}
		}
		if i >= m && j < n { // reste de b : insertions
			j = n
		} else if j >= n && i < m { // reste de a : suppressions
			i = m
		}
		tag := "replace"
		if i1 == i {
			tag = "insert"
		} else if j1 == j {
			tag = "delete"
		}
		ops = append(ops, opcode{tag, i1, i, j1, j})
	}
	return ops
}

// UnifiedDiff : diff unifie entre deux contenus au format
// a/<path> b/<path>, comme difflib.unified_diff (contexte 3 lignes).
// Chaine vide si aucun changement.
//
// Algorithme fidele a difflib : groupes d'opcodes fusionnes en hunks,
// chaque hunk garde jusqu'a 3 lignes de contexte avant et apres le
// changement ; un bloc commun plus long est coupe entre la queue du
// hunk precedent et la tete du suivant.
func UnifiedDiff(oldText, newText, path string) string {
	a := splitKeepEnds(oldText)
	b := splitKeepEnds(newText)
	ops := lcsOpcodes(a, b)

	const ctx = 3
	var hunks []string
	var cur []string
	var hA, hB, hLenA, hLenB int
	inHunk := false

	flush := func() {
		if !inHunk {
			return
		}
		hunks = append(hunks, hunkHeader(hA, hLenA, hB, hLenB)+strings.Join(cur, ""))
		cur = nil
		hLenA, hLenB = 0, 0
		inHunk = false
	}

	for _, op := range ops {
		switch op.tag {
		case "equal":
			keep := op.i2 - op.i1
			if !inHunk {
				// hors hunk : pas de contexte ouvert tant qu'aucun changement
				// n'a ete vu ; la tete de contexte sera ouverte par le
				// prochain changement (case ci-dessous) en regardant en arriere.
				continue
			}
			if keep <= ctx {
				// bloc commun court : entierement dans le hunk
				for k := op.i1; k < op.i2; k++ {
					cur = append(cur, " "+a[k])
					hLenA++
					hLenB++
				}
				continue
			}
			// bloc commun long : ctx lignes de queue ferment le hunk
			for k := op.i1; k < op.i1+ctx; k++ {
				cur = append(cur, " "+a[k])
				hLenA++
				hLenB++
			}
			flush()
		case "replace", "delete", "insert":
			if !inHunk {
				// ouverture : jusqu'a ctx lignes de contexte de tete
				// reculees dans le bloc commun precedent
				hA, hB = op.i1, op.j1
				var head []string
				eqBefore := prevEqualLen(ops, op)
				n := ctx
				if eqBefore < n {
					n = eqBefore
				}
				for k := n; k > 0; k-- {
					head = append(head, " "+a[op.i1-k])
					hLenA++
					hLenB++
					hA--
					hB--
				}
				cur = append(cur, head...)
				inHunk = true
			}
			for k := op.i1; k < op.i2; k++ {
				cur = append(cur, "-"+a[k])
				hLenA++
			}
			for k := op.j1; k < op.j2; k++ {
				cur = append(cur, "+"+b[k])
				hLenB++
			}
		}
	}
	flush()
	if len(hunks) == 0 {
		return ""
	}
	var out strings.Builder
	out.WriteString(fmt.Sprintf("--- a/%s\n+++ b/%s\n", path, path))
	for _, h := range hunks {
		out.WriteString(h)
	}
	return out.String()
}

// prevEqualLen : longueur du bloc equal qui precede immediatement op
// (0 si aucun) : sert a reculer le contexte de tete du hunk.
func prevEqualLen(ops []opcode, op opcode) int {
	for i := len(ops) - 1; i >= 0; i-- {
		if ops[i] == op {
			if i == 0 {
				return 0
			}
			prev := ops[i-1]
			if prev.tag == "equal" {
				return prev.i2 - prev.i1
			}
			return 0
		}
	}
	return 0
}

// hunkHeader : ligne @@ -s,n +s,n @@ au format difflib.
func hunkHeader(hA, hLenA, hB, hLenB int) string {
	f := func(start, length int) string {
		if length == 1 {
			return fmt.Sprintf("%d", start+1)
		}
		if length == 0 {
			return fmt.Sprintf("%d,0", start)
		}
		return fmt.Sprintf("%d,%d", start+1, length)
	}
	return fmt.Sprintf("@@ -%s +%s @@\n", f(hA, hLenA), f(hB, hLenB))
}

// splitKeepEnds : lignes avec leur fin (comme splitlines(keepends=True)).
func splitKeepEnds(s string) []string {
	if s == "" {
		return nil
	}
	var out []string
	start := 0
	for k := 0; k < len(s); k++ {
		if s[k] == '\n' {
			out = append(out, s[start:k+1])
			start = k + 1
		}
	}
	if start < len(s) {
		out = append(out, s[start:])
	}
	return out
}

// Truncate : tronque la sortie renvoyee au modele pour proteger le contexte.
// Fidele a truncate() du Python : coupe au dernier saut de ligne complet.
func Truncate(text string, limit int) string {
	if len(text) <= limit {
		return text
	}
	cut := text[:limit]
	nl := strings.LastIndexByte(cut, '\n')
	if nl > limit/2 {
		cut = cut[:nl]
	}
	return cut + fmt.Sprintf("\n... [sortie tronquee, %d caracteres omis]", len(text)-len(cut))
}
