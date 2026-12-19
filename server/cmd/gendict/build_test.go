package main

import (
	"iter"
	"testing"

	"proofreader/internal/words"
)

func accepting(known ...string) checker {
	return func(words iter.Seq[string]) (map[string]bool, error) {
		set := map[string]bool{}
		for _, word := range known {
			set[word] = true
		}
		out := map[string]bool{}
		for word := range words {
			if set[word] {
				out[word] = true
			}
		}
		return out, nil
	}
}

func TestOnlyMisspellingsWithASingleFixGetOne(t *testing.T) {
	pt := accepting("já", "jã", "não", "dúvida", "duvida", "mãe", "Júlia", "avô", "avó")
	entries, err := build(
		[]string{"não", "dúvida", "mãe", "júlia", "avô", "avó", "inventadá", "já", "jã"},
		map[string]int{"já": 9000, "jã": 9, "avô": 500, "avó": 400},
		[]string{"don't", "it's", "cat's", "its", "Julia", "Mae"},
		[]string{"teh->the", "its->is", "wich->which, witch,", "nao->now"},
		[]string{"dúvida"},
		[]string{"derrepente\tde repente"},
		pt)
	if err != nil {
		t.Fatalf("build: %v", err)
	}
	want := map[string]string{"nao": "não", "duvida": "dúvida", "mae": "mãe", "julia": "", "avo": "", "dont": "don't", "teh": "the", "ja": "já", "derrepente": "de repente"}
	for word, fix := range want {
		if got, found := entries[word]; !found || got != fix {
			t.Errorf("%s: got %q (found %v), want %q", word, got, found, fix)
		}
	}
	for _, word := range []string{"its", "wich", "cats", "inventada"} {
		if fix := entries[word]; fix != "" {
			t.Errorf("%s: got the fix %q, want none", word, fix)
		}
	}
}

func TestRealWordsASlipAwayAreProtected(t *testing.T) {
	counts := map[string]int{"comprimento": 50000, "situação": 9000, "acabar": 90000, "colidiram": 198, "raro": 25, "inventada": 4000, "pouquissimo": 3, "acabbar": 9500, "acabarr": 5}
	pt := accepting("Comprimento", "Situação", "Acabar", "Colidiram", "Raro")
	known, err := frequent(counts, pt)
	if err != nil {
		t.Fatalf("frequent: %v", err)
	}
	if len(known) != 5 || known["comprimento"] != words.Uses(words.Quarters(50000)) {
		t.Fatalf("known %v", known)
	}
	real := slipsIn(known, 2, map[string]bool{"comprimennto": true, "situáção": true, "colidiam": true}, map[string]bool{"comprimetno": true})
	real["situasão"] = true
	protected := protect(words.NewFixer(words.Portuguese, known, nil, nil), known, counts, 2, real)
	for _, word := range []string{"comprimennto", "situáção", "colidiam", "comprimetno", "situasão", "acabbar"} {
		if !protected[word] {
			t.Errorf("%s is not protected: %v", word, protected)
		}
	}
	if protected["comprimento"] || protected["acabarr"] {
		t.Errorf("protected %v", protected)
	}
}

func TestNamesAndWordsUsedWithoutTheAccentAreLeftAlone(t *testing.T) {
	entries, err := build([]string{"anã", "romã", "não", "pé", "luís", "três"},
		map[string]int{"anã": 558, "ana": 6115, "romã": 900, "não": 900000, "nao": 2000, "pé": 60000, "luís": 1300, "luis": 3400, "três": 90000},
		nil, []string{"aneel->anneal"}, nil, nil, accepting("anã", "romã", "não", "pé", "Luís", "três", "Roma", "PE", "ANEEL"))
	if err != nil {
		t.Fatalf("build: %v", err)
	}
	for word, want := range map[string]string{"ana": "", "roma": "", "nao": "não", "pe": "", "luis": "", "tres": "três", "aneel": ""} {
		if entries[word] != want {
			t.Errorf("%s: got %q, want %q", word, entries[word], want)
		}
	}
}
