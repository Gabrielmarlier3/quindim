package memory

import (
	"bufio"
	"bytes"
	"compress/gzip"
	"math/rand/v2"
	"os"
	"slices"
	"strings"
	"testing"
)

// TestMeasureGuesses reports how the guesser does on a private list of "typed<TAB>meant" lines, an empty meant for a word to leave alone.
func TestMeasureGuesses(t *testing.T) {
	path := os.Getenv("QUINDIM_EVAL")
	if path == "" {
		t.Skip("set QUINDIM_EVAL to a file of pairs")
	}
	guesser, err := embedded()
	if err != nil {
		t.Fatal(err)
	}
	zipped, err := gzip.NewReader(bytes.NewReader(dictionary))
	if err != nil {
		t.Fatal(err)
	}
	listed := map[string]string{}
	for lines := bufio.NewScanner(zipped); lines.Scan(); {
		original, suggestion, _ := strings.Cut(lines.Text(), "\t")
		listed[original] = suggestion
	}
	var right, wrong, spoiled []string
	for _, line := range fileLines(t, path) {
		fields := strings.Split(line+"\t", "\t")
		typed, meant := fields[0], fields[1]
		if _, found := listed[typed]; found || typed == meant {
			continue
		}
		switch got, sure := guesser.Guess(typed); {
		case !sure:
		case meant == "":
			spoiled = append(spoiled, typed+">"+got)
		case got == meant:
			right = append(right, typed+">"+got)
		default:
			wrong = append(wrong, typed+">"+got)
		}
	}
	t.Logf("right %d", len(right))
	t.Logf("wrong %d %v", len(wrong), wrong)
	t.Logf("changed but should not %d %v", len(spoiled), spoiled)
}

// TestMeasureMadeUpTypos reports how often a guess is right for random slips of words the limits were not tuned on.
func TestMeasureMadeUpTypos(t *testing.T) {
	path := os.Getenv("QUINDIM_EVAL_WORDS")
	if path == "" {
		t.Skip("set QUINDIM_EVAL_WORDS to a list of real words")
	}
	guesser, err := embedded()
	if err != nil {
		t.Fatal(err)
	}
	var common []string
	for word, count := range guesser.counts {
		if count >= commonEnough && len([]rune(word)) >= 5 {
			common = append(common, word)
		}
	}
	slices.Sort(common)
	random := rand.New(rand.NewPCG(1, 2))
	kinds := []string{"swapped", "missing", "doubled", "neighbor", "random"}
	for _, kind := range kinds {
		made, fixed, right := 0, 0, 0
		for made < 4000 {
			meant := common[random.IntN(len(common))]
			typed := []rune(meant)
			i := 1 + random.IntN(len(typed)-2)
			switch kind {
			case "swapped":
				typed[i], typed[i+1] = typed[i+1], typed[i]
			case "missing":
				typed = slices.Delete(typed, i, i+1)
			case "doubled":
				typed = slices.Insert(typed, i, typed[i])
			case "neighbor":
				var near []rune
				for _, c := range alphabet {
					if c != typed[i] && nearKeys(typed[i], c) {
						near = append(near, c)
					}
				}
				if len(near) == 0 {
					continue
				}
				typed[i] = near[random.IntN(len(near))]
			case "random":
				typed = slices.Insert(typed, i, rune(alphabet[random.IntN(len(alphabet))]))
			}
			word := string(typed)
			if word == meant || guesser.counts[word] > 0 || guesser.protected[word] {
				continue
			}
			made++
			if got, sure := guesser.Guess(word); sure {
				fixed++
				if got == meant {
					right++
				}
			}
		}
		t.Logf("%-8s made %d, fixed %d, right %d (%.1f%% of the fixes)", kind, made, fixed, right, 100*float64(right)/float64(max(fixed, 1)))
	}
	real, changed := 0, []string{}
	for _, word := range fileLines(t, path) {
		if word != strings.ToLower(word) || guesser.counts[word] > 0 {
			continue
		}
		real++
		if got, sure := guesser.Guess(word); sure {
			changed = append(changed, word+">"+got)
		}
	}
	t.Logf("real words outside the list: %d, changed %d, such as %v", real, len(changed), changed[:min(len(changed), 40)])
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
