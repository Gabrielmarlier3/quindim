package memory

import (
	"bufio"
	"bytes"
	"compress/gzip"
	_ "embed"
	"fmt"
	"math"
	"slices"
	"strconv"
	"strings"
	"sync"
	"unicode/utf8"
)

//go:embed data/words.tsv.gz
var wordList []byte

const (
	shortestGuess = 4
	commonEnough  = 200
	clearWinner   = 1.0
	costliestSlip = 1.5
)

const alphabet = "abcdefghijklmnopqrstuvwxyz"

var accents = strings.NewReplacer("á", "a", "à", "a", "â", "a", "ã", "a", "é", "e", "ê", "e", "í", "i", "ó", "o", "ô", "o", "õ", "o", "ú", "u", "ü", "u", "ç", "c")

var soundPairs = []string{"sc", "sz", "sx", "xz", "jg", "ou", "ei", "mn", "lu"}

// Bare is the word without its Portuguese accents.
func Bare(word string) string {
	return accents.Replace(word)
}

// SoundsLike says whether people mix the two letters up because they can sound the same.
func SoundsLike(a, b rune) bool {
	return slices.Contains(soundPairs, string([]rune{a, b})) || slices.Contains(soundPairs, string([]rune{b, a}))
}

// Guesser names the word a misspelling was almost surely meant to be.
type Guesser struct {
	counts    map[string]int
	byBare    map[string][]string
	protected map[string]bool
}

// NewGuesser takes how often each word is used and the real words that must never be changed.
func NewGuesser(counts map[string]int, protected map[string]bool) *Guesser {
	byBare := map[string][]string{}
	for word := range counts {
		bare := Bare(word)
		byBare[bare] = append(byBare[bare], word)
	}
	return &Guesser{counts: counts, byBare: byBare, protected: protected}
}

// Guess returns the one word a lowercase unknown word stands for, only when a single slip of the fingers or of spelling explains it far better than any other.
func (g *Guesser) Guess(word string) (string, bool) {
	if g.counts[word] > 0 || g.protected[word] {
		return "", false
	}
	typed := []rune(Bare(word))
	costs := g.candidates(word, typed)
	best, top, second := "", math.Inf(-1), math.Inf(-1)
	for candidate, cost := range costs {
		score := math.Log10(float64(g.counts[candidate])) - cost
		switch {
		case score > top:
			best, top, second = candidate, score, top
		case score > second:
			second = score
		}
	}
	if best == "" || g.counts[best] < commonEnough || costs[best] > costliestSlip || top-second < clearWinner || !sure(typed, []rune(Bare(best))) {
		return "", false
	}
	if utf8.RuneCountInString(word) < shortestGuess && Bare(word) != Bare(best) {
		return "", false
	}
	return best, true
}

// candidates lists the words one change away from the typed one, with how unlikely that change is.
func (g *Guesser) candidates(word string, typed []rune) map[string]float64 {
	costs := map[string]float64{}
	add := func(bare []rune, cost float64) {
		for _, candidate := range g.byBare[string(bare)] {
			if known, found := costs[candidate]; candidate != word && (!found || cost < known) {
				costs[candidate] = cost
			}
		}
	}
	add(typed, 0.2)
	n := len(typed)
	edited := make([]rune, 0, n+1)
	for i := 0; i <= n; i++ {
		head, tail := typed[:i], typed[i:]
		if len(tail) > 0 {
			add(append(append(edited[:0], head...), tail[1:]...), extraCost(typed, i))
		}
		if len(tail) > 1 && tail[0] != tail[1] {
			add(append(append(edited[:0], head...), append([]rune{tail[1], tail[0]}, tail[2:]...)...), 0.5)
		}
		for _, c := range alphabet {
			if len(tail) > 0 && c != tail[0] {
				cost := 3.0
				if nearKeys(tail[0], c) || SoundsLike(tail[0], c) {
					cost = 1.0
				}
				add(append(append(append(edited[:0], head...), c), tail[1:]...), cost)
			}
			cost := 1.3
			switch {
			case i == n:
				cost = 2.5
			case c == 'h' || (i > 0 && typed[i-1] == c) || typed[i] == c:
				cost = 0.8
			}
			add(append(append(append(edited[:0], head...), c), tail...), cost)
		}
	}
	return costs
}

// extraCost is how unlikely it is that the letter at i was typed by mistake.
func extraCost(typed []rune, i int) float64 {
	c := typed[i]
	before := i > 0 && typed[i-1] == c
	after := i+1 < len(typed) && typed[i+1] == c
	switch {
	case before || after:
		return 0.7
	case (i > 0 && nearKeys(c, typed[i-1])) || (i+1 < len(typed) && nearKeys(c, typed[i+1])):
		return 1.2
	}
	return 2.5
}

// nearKeys says whether two letters sit next to each other on a QWERTY keyboard.
func nearKeys(a, b rune) bool {
	ax, ay, aok := key(a)
	bx, by, bok := key(b)
	return aok && bok && math.Abs(ax-bx) <= 1.3 && math.Abs(ay-by) <= 1
}

// key is where a letter sits on a QWERTY keyboard.
func key(letter rune) (float64, float64, bool) {
	for row, keys := range []string{"qwertyuiop", "asdfghjkl", "zxcvbnm"} {
		if column := strings.IndexRune(keys, letter); column >= 0 {
			return float64(column) + []float64{0, 0.25, 0.75}[row], float64(row), true
		}
	}
	return 0, 0, false
}

// sure says whether the change is of a kind safe to make unasked: accent, swapped, doubled or silent letter, or same sound.
func sure(typed, meant []rune) bool {
	if len(typed) == len(meant) {
		var differ []int
		for i := range typed {
			if typed[i] != meant[i] {
				differ = append(differ, i)
			}
		}
		switch len(differ) {
		case 0:
			return true
		case 1:
			return SoundsLike(typed[differ[0]], meant[differ[0]])
		}
		i, j := differ[0], differ[1]
		return len(differ) == 2 && j == i+1 && typed[i] == meant[j] && typed[j] == meant[i]
	}
	long, short := typed, meant
	if len(long) < len(short) {
		long, short = short, long
	}
	i := 0
	for i < len(short) && long[i] == short[i] {
		i++
	}
	c := long[i]
	return c == 'h' || (i > 0 && long[i-1] == c) || (i+1 < len(long) && long[i+1] == c)
}

var embedded = sync.OnceValues(func() (*Guesser, error) { return readGuesser(wordList) })

// readGuesser reads lines of a word and its count, or of a protected word and nothing.
func readGuesser(zipped []byte) (*Guesser, error) {
	reader, err := gzip.NewReader(bytes.NewReader(zipped))
	if err != nil {
		return nil, fmt.Errorf("memory: open the word list: %w", err)
	}
	counts, protected := map[string]int{}, map[string]bool{}
	lines := bufio.NewScanner(reader)
	for lines.Scan() {
		word, count, _ := strings.Cut(lines.Text(), "\t")
		if count == "" {
			protected[word] = true
			continue
		}
		if counts[word], err = strconv.Atoi(count); err != nil {
			return nil, fmt.Errorf("memory: read the count of a word: %w", err)
		}
	}
	if err := lines.Err(); err != nil {
		return nil, fmt.Errorf("memory: read the word list: %w", err)
	}
	return NewGuesser(counts, protected), nil
}
