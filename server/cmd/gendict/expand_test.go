package main

import (
	"maps"
	"os"
	"path/filepath"
	"slices"
	"testing"
)

func TestExpandFollowsTheAffixes(t *testing.T) {
	dict := filepath.Join(t.TempDir(), "xx")
	aff := "SET UTF-8\nFORBIDDENWORD !\nPFX R Y 1\nPFX R 0 re [^r]\nSFX V Y 2\nSFX V ar ou ar\nSFX V ar ado/S ar\nSFX S Y 1\nSFX S 0 s [aeo]\n"
	dic := "5\nfalar/VR\ncasa/S\tpo:noun\nguarda-chuva/S\nRoma\nerado/!S\n"
	for name, text := range map[string]string{".aff": aff, ".dic": dic} {
		if err := os.WriteFile(dict+name, []byte(text), 0o600); err != nil {
			t.Fatal(err)
		}
	}
	every, err := expand(dict)
	if err != nil {
		t.Fatalf("expand: %v", err)
	}
	want := []string{"casa", "casas", "falado", "falados", "falar", "falou", "refalado", "refalados", "refalar", "refalou", "roma"}
	if got := slices.Sorted(maps.Keys(every)); !slices.Equal(got, want) {
		t.Errorf("got %v, want %v", got, want)
	}
}
