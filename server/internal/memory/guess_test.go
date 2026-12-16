package memory

import (
	"path/filepath"
	"testing"
	"time"
)

func TestOnlyASureSlipIsGuessed(t *testing.T) {
	guesser := NewGuesser(map[string]int{
		"agora": 90000, "sogra": 300, "problema": 5000, "muito": 80000, "homem": 40000,
		"não": 900000, "chateado": 900, "porque": 60000, "coisa": 30000, "cosa": 2000, "raro": 50,
	}, map[string]bool{"agroa": true})
	for typed, want := range map[string]string{
		"aogra": "agora", "porblema": "problema", "muiito": "muito", "omem": "homem", "chatiado": "chateado",
		"nào": "não", "mto": "", "porqie": "", "problma": "", "problemaz": "", "agroa": "", "sogra": "", "rraro": "",
	} {
		got, sure := guesser.Guess(typed)
		if got != want || sure != (want != "") {
			t.Errorf("%s: got %q (%v), want %q", typed, got, sure, want)
		}
	}
}

func TestATieIsNotGuessed(t *testing.T) {
	guesser := NewGuesser(map[string]int{"vovó": 1000, "vovô": 900}, nil)
	if got, sure := guesser.Guess("vovo"); sure {
		t.Errorf("vovo: got %q, want none", got)
	}
}

func TestGuessLeavesAloneWhatWasTurnedDownOrJudged(t *testing.T) {
	store, err := Open(filepath.Join(t.TempDir(), "memory.db"), time.Now)
	if err != nil {
		t.Fatalf("Open: %v", err)
	}
	t.Cleanup(func() { store.Close() })
	words := []string{"aogra", "porblema", "tmabem", "friera"}
	got, err := store.Guess("pt-BR", words)
	if err != nil {
		t.Fatalf("Guess: %v", err)
	}
	if got["aogra"] != "agora" || got["porblema"] != "problema" || got["tmabem"] != "também" {
		t.Fatalf("guesses %v", got)
	}
	if err := store.Decline("pt-BR", "aogra"); err != nil {
		t.Fatalf("Decline: %v", err)
	}
	if err := store.Learn("pt-BR", "sentence", []Edit{{Original: "porblema", Suggestion: "porblema", Kind: "spelling"}}, nil); err != nil {
		t.Fatalf("Learn: %v", err)
	}
	if err := store.Learn("pt-BR", "another", []Edit{{Original: "tmabem", Suggestion: "tambem", Kind: "spelling", Always: true}}, nil); err != nil {
		t.Fatalf("Learn: %v", err)
	}
	got, err = store.Guess("pt-BR", words)
	if err != nil {
		t.Fatalf("Guess: %v", err)
	}
	for _, word := range []string{"aogra", "porblema", "tmabem"} {
		if fix, found := got[word]; found {
			t.Errorf("%s: got %q, want it left alone", word, fix)
		}
	}
}
