package main

import "testing"

func accepting(known ...string) checker {
	return func(words []string) (map[string]bool, error) {
		set := map[string]bool{}
		for _, word := range known {
			set[word] = true
		}
		out := map[string]bool{}
		for _, word := range words {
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
		pt)
	if err != nil {
		t.Fatalf("build: %v", err)
	}
	want := map[string]string{"nao": "não", "duvida": "", "mae": "mãe", "julia": "", "avo": "", "dont": "don't", "teh": "the", "ja": "já"}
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
