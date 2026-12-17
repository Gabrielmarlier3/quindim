package check

import (
	"path/filepath"
	"strings"
	"testing"
	"time"

	"proofreader/internal/memory"
)

func TestWordsFixesOnlySureWordsWithoutTheModel(t *testing.T) {
	store, err := memory.Open(filepath.Join(t.TempDir(), "memory.db"), time.Now)
	if err != nil {
		t.Fatalf("Open: %v", err)
	}
	t.Cleanup(func() { store.Close() })
	service := &Service{Memory: store, Now: time.Now}

	result, err := service.Words([]string{"Nao duvida, voce wasn't em nao.com "}, "pt-BR")
	if err != nil {
		t.Fatalf("Words: %v", err)
	}
	issues := result[0].Issues
	if len(issues) != 2 || issues[0].Suggestion != "Não" || issues[1].Original != "voce" || issues[1].Suggestion != "você" {
		t.Fatalf("issues %+v", issues)
	}
	if issues[1].Start != 12 || issues[1].End != 16 {
		t.Fatalf("voce at %d-%d, want 12-16", issues[1].Start, issues[1].End)
	}

	if err := service.Forget("voce", "pt-BR", "voce"); err != nil {
		t.Fatalf("Forget: %v", err)
	}
	result, err = service.Words([]string{"voce nao vai "}, "pt-BR")
	if err != nil {
		t.Fatalf("Words: %v", err)
	}
	if len(result[0].Issues) != 1 || result[0].Issues[0].Original != "nao" {
		t.Fatalf("after turning voce down: %+v", result[0].Issues)
	}
}

func sureOf(t *testing.T, service *Service, text string) string {
	t.Helper()
	result, err := service.Words([]string{text}, "pt-BR")
	if err != nil {
		t.Fatalf("Words: %v", err)
	}
	var got []string
	for _, issue := range result[0].Issues {
		got = append(got, issue.Original+">"+issue.Suggestion)
	}
	return strings.Join(got, " ")
}

func TestWordsFixesTyposButNotNamesTagsOrAcronyms(t *testing.T) {
	store, err := memory.Open(filepath.Join(t.TempDir(), "memory.db"), time.Now)
	if err != nil {
		t.Fatalf("Open: %v", err)
	}
	t.Cleanup(func() { store.Close() })
	service := &Service{Memory: store, Now: time.Now}

	for text, want := range map[string]string{
		"eu tive um porblema aogra ":                               "porblema>problema aogra>agora",
		"isso fica muito lonje daqui ":                             "lonje>longe",
		"Joao veio com a familia ":                                 "familia>família",
		"Voce veio. Nao sei ":                                      "Voce>Você Nao>Não",
		"Porblema com o Porblema ":                                 "",
		"ele fez @porblema #aogra PORBLEMA porblema-aogra aogra2 ": "",
		"Béatrice saiu e vai de\u00adcla\u00adrar isso ":           "",
		"falei com a Ana Paes e o Antonio em Roma ":                "",
		"falei com a ana e o antonio em roma ":                     "",
		"a UE e o PE e o CE subiram o ipca ":                       "",
		"aquela dobrinha da quimio que eu investig ":               "",
		"the problm is that california and india are far ":         "",
		"i dont know what they said about teh man ":                "dont>don't teh>the",
		"nao sei se dont existe aqui ":                             "nao>não",
	} {
		if got := sureOf(t, service, text); got != want {
			t.Errorf("%q: got %q, want %q", text, got, want)
		}
	}

	if err := service.Forget("Falei aogra", "pt-BR", "aogra"); err != nil {
		t.Fatalf("Forget: %v", err)
	}
	if got := sureOf(t, service, "eu vou aogra "); got != "" {
		t.Errorf("after turning the fix down: %q", got)
	}
}

func TestNothingWritesANeverWordOnItsOwn(t *testing.T) {
	issues := place("Vi a pcia e um pniho com ela, sua caçete.", []memory.Edit{
		{Original: "pcia", Suggestion: "pica", Kind: "spelling"},
		{Original: "um pniho", Suggestion: "um pinho", Kind: "spelling"},
		{Original: "caçete", Suggestion: "cacete", Kind: "spelling"},
	})
	if len(issues) != 3 || !issues[0].Ask || issues[1].Ask || !issues[2].Ask {
		t.Fatalf("issues %+v", issues)
	}
	if issues := place("Que pica grande", []memory.Edit{{Original: "pica grande", Suggestion: "pica enorme", Kind: "spelling"}}); issues[0].Ask {
		t.Fatalf("asks about a word the person wrote: %+v", issues)
	}
}
