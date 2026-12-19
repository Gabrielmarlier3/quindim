package words

import (
	"bufio"
	"cmp"
	"os"
	"strings"
	"testing"

	"proofreader/internal/memory"
)

// TestMeasureText writes beside each file of texts every change the fixes make to it and every word they underline.
func TestMeasureText(t *testing.T) {
	paths := strings.Fields(os.Getenv("QUINDIM_EVAL_TEXT"))
	if len(paths) == 0 {
		t.Skip("set QUINDIM_EVAL_TEXT to files of sentences")
	}
	lists := open(t)
	doubter, err := OpenDoubter(lists, "../../../lists/full")
	if err != nil {
		t.Fatal(err)
	}
	locale := cmp.Or(os.Getenv("QUINDIM_EVAL_LOCALE"), "pt-BR")
	for _, path := range paths {
		file, err := os.Open(path)
		if err != nil {
			t.Fatal(err)
		}
		defer file.Close()
		changes, err := os.Create(path + ".changes")
		if err != nil {
			t.Fatal(err)
		}
		defer changes.Close()
		underlined, err := os.Create(path + ".doubts")
		if err != nil {
			t.Fatal(err)
		}
		defer underlined.Close()
		cases, words, doubts := 0, 0, 0
		right, wrong, other := map[string]int{}, map[string]int{}, map[string]int{}
		for lines := bufio.NewScanner(file); lines.Scan(); {
			sentence, pair, hasMistake := strings.Cut(lines.Text(), "\t")
			typed, meant, _ := strings.Cut(pair, "\t")
			words += len(memory.Tokens(sentence))
			cases++
			for _, doubt := range doubter.Doubts(sentence, locale, accepted) {
				doubts++
				underlined.WriteString(strings.Join([]string{doubt.Original, strings.Join(doubt.Options, ", "), sentence}, "\t") + "\n")
			}
			for _, fix := range lists.Sure(sentence, locale, accepted) {
				by := "dictionary"
				if fix.Typo {
					by = "typo"
				}
				switch {
				case !hasMistake || fix.Original != typed:
					other[by]++
				case fix.Suggestion == meant:
					right[by]++
				default:
					wrong[by]++
				}
				changes.WriteString(strings.Join([]string{by, fix.Original, fix.Suggestion, meant, sentence}, "\t") + "\n")
			}
		}
		t.Logf("%s: %d sentences, %d words; right %v, wrong %v, changes to the rest %v, %d underlined", path, cases, words, right, wrong, other, doubts)
	}
}
