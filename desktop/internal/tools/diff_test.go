// Tests : diff unifie et troncature (fidele aux tests Python test_tools.py).
package tools

import (
	"strings"
	"testing"
)

func TestUnifiedDiffSimple(t *testing.T) {
	old := "ligne 1\nligne 2\nligne 3\n"
	new := "ligne 1\nligne modifiee\nligne 3\n"
	d := UnifiedDiff(old, new, "exemple.txt")
	for _, want := range []string{"--- a/exemple.txt", "+++ b/exemple.txt",
		"@@ -1,3 +1,3 @@", "-ligne 2", "+ligne modifiee"} {
		if !strings.Contains(d, want) {
			t.Fatalf("attendu %q dans le diff :\n%s", want, d)
		}
	}
	if strings.Contains(d, "-ligne 1") || strings.Contains(d, "+ligne 3") {
		t.Fatalf("lignes inchangees marquees comme modifiees :\n%s", d)
	}
}

func TestUnifiedDiffIdentique(t *testing.T) {
	d := UnifiedDiff("a\nb\n", "a\nb\n", "x")
	if d != "" {
		t.Fatalf("diff non vide pour contenus identiques : %q", d)
	}
}

func TestUnifiedDiffCreation(t *testing.T) {
	d := UnifiedDiff("", "nouveau contenu\n", "f.txt")
	if !strings.Contains(d, "+nouveau contenu") {
		t.Fatalf("creation sans ajout :\n%s", d)
	}
}

func TestUnifiedDiffContexte3Lignes(t *testing.T) {
	// 7 lignes, modification au milieu : 3 lignes de contexte autour
	var sb strings.Builder
	for i := 1; i <= 7; i++ {
		sb.WriteString("ligne ")
		sb.WriteString(strings.Repeat("x", i))
		sb.WriteString("\n")
	}
	old := sb.String()
	newStr := strings.Replace(old, "ligne xxxx", "ligne YYYY", 1)
	d := UnifiedDiff(old, newStr, "ctx.txt")
	lines := strings.Split(d, "\n")
	added, removed, ctx := 0, 0, 0
	for _, l := range lines {
		switch {
		case strings.HasPrefix(l, "+") && !strings.HasPrefix(l, "+++"):
			added++
		case strings.HasPrefix(l, "-") && !strings.HasPrefix(l, "---"):
			removed++
		case strings.HasPrefix(l, " "):
			ctx++
		}
	}
	if added != 1 || removed != 1 {
		t.Fatalf("attendu 1 ajout et 1 suppression, eu %d/%d :\n%s", added, removed, d)
	}
	if ctx != 6 { // 3 avant + 3 apres
		t.Fatalf("attendu 6 lignes de contexte, eu %d :\n%s", ctx, d)
	}
}

func TestTruncate(t *testing.T) {
	if got := Truncate("court", 100); got != "court" {
		t.Fatalf("texte court modifie : %q", got)
	}
	long := strings.Repeat("abcdefghij", 1000) // 10000 caracteres
	got := Truncate(long, 8000)
	if !strings.Contains(got, "sortie tronquee") {
		t.Fatalf("mention de troncature absente : %q...", got[:80])
	}
	if len(got) < 8000 {
		t.Fatalf("texte coupe trop court : %d", len(got))
	}
}

func TestSplitKeepEnds(t *testing.T) {
	got := splitKeepEnds("a\nb\nc")
	if len(got) != 3 || got[0] != "a\n" || got[2] != "c" {
		t.Fatalf("splitKeepEnds inattendu : %q", got)
	}
	if splitKeepEnds("") != nil {
		t.Fatal("chaine vide non nulle")
	}
	got = splitKeepEnds("a\nb\n")
	if len(got) != 2 {
		t.Fatalf("fin de ligne finale mal geree : %q", got)
	}
}
