package words

import (
	"bytes"
	"compress/gzip"
	"os"
	"path/filepath"
	"strings"
	"testing"
)

func TestKnownKeepsEveryWordAndNoOther(t *testing.T) {
	all := strings.Fields("casa casas casar casaco asa asas às é a ação ações nação nações ba babá")
	var buffer bytes.Buffer
	zipped := gzip.NewWriter(&buffer)
	if err := WriteKnown(zipped, "abcnorsáàãçéõe", append([]string(nil), all...)); err != nil {
		t.Fatalf("WriteKnown: %v", err)
	}
	zipped.Close()
	path := filepath.Join(t.TempDir(), "words.pack")
	if err := os.WriteFile(path, buffer.Bytes(), 0o600); err != nil {
		t.Fatal(err)
	}
	known, err := OpenKnown(path)
	if err != nil {
		t.Fatalf("OpenKnown: %v", err)
	}
	for _, word := range all {
		if !known.Has(word) || !known.Begins(word) {
			t.Errorf("%s is missing", word)
		}
	}
	for _, word := range []string{"", "c", "cas", "casac", "casacos", "naçõe", "zebra", "ab"} {
		if known.Has(word) {
			t.Errorf("%q is there", word)
		}
	}
	if !known.Begins("casac") || known.Begins("casab") {
		t.Error("beginnings")
	}
	if err := WriteKnown(&buffer, "ab", []string{"abc"}); err == nil {
		t.Error("a letter outside the alphabet was taken")
	}
}

func TestMistakesKeptByHandAreNoPortugueseWordsButLeadToThem(t *testing.T) {
	doubter, err := OpenDoubter(open(t), "../../../lists/full")
	if err != nil {
		t.Fatal(err)
	}
	for _, line := range fileLines(t, "../../../lists/mistakes.txt") {
		wrong, right, _ := strings.Cut(line, "\t")
		if right == "" {
			continue
		}
		if doubter.portuguese.Has(wrong) {
			t.Errorf("%s is a word", wrong)
		}
		if !doubter.lists.common(right) {
			t.Errorf("%s is not a frequent word", right)
		}
	}
}
