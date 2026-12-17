package check

import (
	"bufio"
	"os"
	"path/filepath"
	"strings"
	"testing"
	"time"

	"proofreader/internal/memory"
)

// TestMeasureText reports what the instant fixes do to texts: "sentence<TAB>typed<TAB>meant" lines for one mistake each, or plain sentences to leave alone.
func TestMeasureText(t *testing.T) {
	paths := strings.Fields(os.Getenv("QUINDIM_EVAL_TEXT"))
	if len(paths) == 0 {
		t.Skip("set QUINDIM_EVAL_TEXT to files of sentences")
	}
	store, err := memory.Open(filepath.Join(t.TempDir(), "memory.db"), time.Now)
	if err != nil {
		t.Fatal(err)
	}
	defer store.Close()
	service := &Service{Memory: store, Now: time.Now}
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
		cases, words := 0, 0
		right, wrong, other := map[string]int{}, map[string]int{}, map[string]int{}
		for lines := bufio.NewScanner(file); lines.Scan(); {
			sentence, pair, hasMistake := strings.Cut(lines.Text(), "\t")
			typed, meant, _ := strings.Cut(pair, "\t")
			words += len(memory.Tokens(sentence))
			cases++
			result, err := service.Words([]string{sentence}, "pt-BR")
			if err != nil {
				t.Fatal(err)
			}
			for _, issue := range result[0].Issues {
				by := "dictionary"
				if issue.Reason == typoReasons["pt-BR"] {
					by = "typo"
				}
				switch {
				case !hasMistake || issue.Original != typed:
					other[by]++
				case issue.Suggestion == meant:
					right[by]++
				default:
					wrong[by]++
				}
				changes.WriteString(strings.Join([]string{by, issue.Original, issue.Suggestion, meant, sentence}, "\t") + "\n")
			}
		}
		t.Logf("%s: %d sentences, %d words; right %v, wrong %v, changes to the rest %v", path, cases, words, right, wrong, other)
	}
}
