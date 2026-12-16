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
	result, err = service.Words([]string{"voce nao "}, "pt-BR")
	if err != nil {
		t.Fatalf("Words: %v", err)
	}
	if len(result[0].Issues) != 1 || result[0].Issues[0].Original != "nao" {
		t.Fatalf("after turning voce down: %+v", result[0].Issues)
	}
}

func TestWordsGuessesTyposButNotNamesTagsOrAcronyms(t *testing.T) {
	store, err := memory.Open(filepath.Join(t.TempDir(), "memory.db"), time.Now)
	if err != nil {
		t.Fatalf("Open: %v", err)
	}
	t.Cleanup(func() { store.Close() })
	service := &Service{Memory: store, Now: time.Now}

	result, err := service.Words([]string{"Porblema aogra. Tmabem falei com Porblema, @porblema #aogra PORBLEMA porblema-aogra aogra2 "}, "pt-BR")
	if err != nil {
		t.Fatalf("Words: %v", err)
	}
	var got []string
	for _, issue := range result[0].Issues {
		got = append(got, issue.Original+">"+issue.Suggestion)
	}
	if want := "Porblema>Problema aogra>agora Tmabem>Também"; strings.Join(got, " ") != want {
		t.Fatalf("got %v, want %s", got, want)
	}

	if err := service.Forget("Falei aogra", "pt-BR", "aogra"); err != nil {
		t.Fatalf("Forget: %v", err)
	}
	result, err = service.Words([]string{"aogra "}, "pt-BR")
	if err != nil {
		t.Fatalf("Words: %v", err)
	}
	if len(result[0].Issues) != 0 {
		t.Fatalf("after turning the guess down: %+v", result[0].Issues)
	}
}
