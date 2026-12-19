package words

import (
	"bufio"
	"math/rand/v2"
	"os"
	"slices"
	"strings"
	"testing"
	"time"
	"unicode/utf8"

	"proofreader/internal/memory"
)

// slipsTried are the ways TestMeasureSlips mistypes a word.
var slipsTried = []struct {
	name string
	make func(word []rune, at int, random *rand.Rand) []rune
}{
	{"swapped", func(word []rune, at int, _ *rand.Rand) []rune {
		word[at], word[at+1] = word[at+1], word[at]
		return word
	}},
	{"missed", func(word []rune, at int, _ *rand.Rand) []rune { return slices.Delete(word, at+1, at+2) }},
	{"doubled", func(word []rune, at int, _ *rand.Rand) []rune { return slices.Insert(word, at, word[at]) }},
	{"near key", func(word []rune, at int, random *rand.Rand) []rune {
		for range 200 {
			if key := rune('a' + random.IntN(26)); key != word[at] && nearKeys(key, word[at]) {
				word[at] = key
				break
			}
		}
		return word
	}},
}

// TestMeasureSlips mistypes a word of each sentence of "locale:path" files and reports what is undone, changed wrongly or given as an option.
func TestMeasureSlips(t *testing.T) {
	files := strings.Fields(os.Getenv("QUINDIM_EVAL_SLIPS"))
	if len(files) == 0 {
		t.Skip("set QUINDIM_EVAL_SLIPS to locale:path files of sentences")
	}
	lists := open(t)
	doubter, err := OpenDoubter(lists, "../../../lists/full")
	if err != nil {
		t.Fatal(err)
	}
	for _, entry := range files {
		locale, path, _ := strings.Cut(entry, ":")
		file, err := os.Open(path)
		if err != nil {
			t.Fatal(err)
		}
		defer file.Close()
		random := rand.New(rand.NewPCG(26, 12))
		type tally struct{ tried, right, wrong, doubted, first, listed int }
		tallies := make([]tally, len(slipsTried))
		spent, slowest := time.Duration(0), time.Duration(0)
		at := 0
		for sentences := bufio.NewScanner(file); sentences.Scan() && at < 24000; {
			sentence := sentences.Text()
			var picks [][2]int
			for _, span := range memory.Tokens(sentence) {
				word := sentence[span[0]:span[1]]
				if utf8.RuneCountInString(word) >= 4 && word == strings.ToLower(word) && mayTouch(sentence, span) == anything && (doubter.portuguese.Has(word) || doubter.english.Has(word)) {
					picks = append(picks, span)
				}
			}
			if len(picks) == 0 {
				continue
			}
			span := picks[random.IntN(len(picks))]
			word := sentence[span[0]:span[1]]
			kind := at % len(slipsTried)
			letters := []rune(word)
			typed := string(slipsTried[kind].make(letters, random.IntN(len(letters)-1), random))
			if typed == word || doubter.portuguese.Has(typed) || doubter.english.Has(typed) {
				continue
			}
			at++
			of := &tallies[kind]
			of.tried++
			text := sentence[:span[0]] + typed + sentence[span[1]:]
			fixed := false
			for _, fix := range lists.Sure(text, locale, accepted) {
				if fix.Original == typed && !fixed {
					fixed = true
					if fix.Suggestion == word {
						of.right++
					} else {
						of.wrong++
					}
				}
			}
			if fixed {
				continue
			}
			start := time.Now()
			doubts := doubter.Doubts(text, locale, accepted)
			took := time.Since(start)
			spent, slowest = spent+took, max(slowest, took)
			for _, doubt := range doubts {
				if doubt.Original == typed {
					of.doubted++
					if doubt.Options[0] == word {
						of.first++
					}
					if slices.Contains(doubt.Options, word) {
						of.listed++
					}
					break
				}
			}
		}
		share := func(a, b int) float64 { return 100 * float64(a) / float64(max(b, 1)) }
		var all tally
		for i, of := range append(tallies, tally{}) {
			name := "all"
			if i < len(slipsTried) {
				name = slipsTried[i].name
				all = tally{all.tried + of.tried, all.right + of.right, all.wrong + of.wrong, all.doubted + of.doubted, all.first + of.first, all.listed + of.listed}
			} else {
				of = all
			}
			t.Logf("%s %-8s %5d: fixed %.1f%%, wrongly %.2f%%; of the rest %.1f%% underlined, the right word first in %.1f%% of those and an option in %.1f%%",
				locale, name, of.tried, share(of.right, of.tried), share(of.wrong, of.tried), share(of.doubted, of.tried-of.right-of.wrong), share(of.first, of.doubted), share(of.listed, of.doubted))
		}
		t.Logf("%s a sentence took %v, the slowest %v", locale, spent/time.Duration(max(at, 1)), slowest)
	}
}

// TestMeasureAccents takes the accents out of texts and reports how many come back.
func TestMeasureAccents(t *testing.T) {
	path := os.Getenv("QUINDIM_EVAL_ACCENTS")
	if path == "" {
		t.Skip("set QUINDIM_EVAL_ACCENTS to a file of Portuguese sentences")
	}
	lists := open(t)
	file, err := os.Open(path)
	if err != nil {
		t.Fatal(err)
	}
	defer file.Close()
	total, back, wrong, left := 0, 0, 0, map[string]int{}
	for sentences := bufio.NewScanner(file); sentences.Scan(); {
		sentence := sentences.Text()
		meant := map[int]string{}
		for _, span := range memory.Tokens(sentence) {
			if word := sentence[span[0]:span[1]]; word == strings.ToLower(word) && Bare(word) != word {
				meant[memory.Units(sentence[:span[0]])] = word
			}
		}
		total += len(meant)
		for _, fix := range lists.Sure(Bare(sentence), "pt-BR", accepted) {
			word, accented := meant[fix.Start]
			switch {
			case !accented:
			case fix.Suggestion == word:
				back++
				delete(meant, fix.Start)
			default:
				wrong++
				delete(meant, fix.Start)
			}
		}
		for _, word := range meant {
			left[word]++
		}
	}
	words := make([]string, 0, len(left))
	for word := range left {
		words = append(words, word)
	}
	slices.SortFunc(words, func(a, b string) int { return left[b] - left[a] })
	t.Logf("%d accented words: %.1f%% came back, %.2f%% as another word; most of those left out: %v", total, 100*float64(back)/float64(total), 100*float64(wrong)/float64(total), words[:min(len(words), 60)])
}
