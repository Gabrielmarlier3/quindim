package words

import (
	"bufio"
	"os"
	"runtime"
	"slices"
	"strings"
	"sync"
	"testing"
	"time"

	"proofreader/internal/memory"
)

// TestMeasureRealWords fails when a word would be changed of the lists of real words.
func TestMeasureRealWords(t *testing.T) {
	paths := strings.Fields(os.Getenv("QUINDIM_EVAL_WORDS"))
	if len(paths) == 0 {
		t.Skip("set QUINDIM_EVAL_WORDS to lists of real words")
	}
	fixer := open(t).fixer
	for _, path := range paths {
		words := fileLines(t, path)
		for i := range words {
			words[i] = strings.ToLower(words[i])
		}
		slices.Sort(words)
		words = slices.Compact(words)
		var group sync.WaitGroup
		var mu sync.Mutex
		var changed []string
		start, jobs := time.Now(), runtime.GOMAXPROCS(0)
		for job := range jobs {
			group.Go(func() {
				for i := job; i < len(words); i += jobs {
					if tokens := memory.Tokens(words[i]); len(tokens) != 1 || tokens[0] != [2]int{0, len(words[i])} {
						continue
					}
					if fix, sure := fixer.Fix(words[i]); sure {
						mu.Lock()
						changed = append(changed, words[i]+">"+fix)
						mu.Unlock()
					}
				}
			})
		}
		group.Wait()
		spent := time.Since(start)
		slices.Sort(changed)
		t.Logf("%s: %d words, %d changed, %.3f ms of one thread a word", path, len(words), len(changed), spent.Seconds()*1000*float64(jobs)/float64(len(words)))
		if len(changed) > 0 {
			t.Errorf("real words changed, such as %v", changed[:min(len(changed), 60)])
		}
	}
}

func fileLines(t *testing.T, path string) []string {
	file, err := os.Open(path)
	if err != nil {
		t.Fatal(err)
	}
	defer file.Close()
	var out []string
	for lines := bufio.NewScanner(file); lines.Scan(); {
		out = append(out, strings.TrimRight(lines.Text(), "\r\n"))
	}
	return out
}
