package memory

import (
	"bufio"
	"bytes"
	"compress/gzip"
	_ "embed"
	"fmt"
	"math"
	"strconv"
	"strings"
	"sync"
)

//go:embed data/words.gz
var wordList []byte

var accents = strings.NewReplacer("á", "a", "à", "a", "â", "a", "ã", "a", "é", "e", "ê", "e", "í", "i", "ó", "o", "ô", "o", "õ", "o", "ú", "u", "ü", "u", "ç", "c")

// Bare is the word without its Portuguese accents.
func Bare(word string) string {
	return accents.Replace(word)
}

// Quarters is how often a word is used as the word list keeps it, in quarters of a power of two.
func Quarters(uses int) int {
	return int(math.Round(math.Log2(float64(uses)) * 4))
}

// Uses is how often a word is used, as far as the word list tells.
func Uses(quarters int) int {
	return int(math.Round(math.Pow(2, float64(quarters)/4)))
}

var embedded = sync.OnceValues(func() (*Fixer, error) { return readWords(wordList) })

// readWords reads the sorted words that gendict wrote: how many letters each shares with the one before, as a letter from A on, the rest of it and,
// for a frequent word, how often it is used; a word without that is only to be left alone.
func readWords(zipped []byte) (*Fixer, error) {
	reader, err := gzip.NewReader(bytes.NewReader(zipped))
	if err != nil {
		return nil, fmt.Errorf("memory: open the word list: %w", err)
	}
	counts, protected := map[string]int{}, map[string]bool{}
	word := ""
	lines := bufio.NewScanner(reader)
	for lines.Scan() {
		rest, uses, frequent := strings.Cut(lines.Text(), "\t")
		if rest == "" || int(rest[0]-'A') > len(word) {
			return nil, fmt.Errorf("memory: the word list is broken after %q", word)
		}
		word = word[:rest[0]-'A'] + rest[1:]
		if !frequent {
			protected[word] = true
			continue
		}
		quarters, err := strconv.Atoi(uses)
		if err != nil {
			return nil, fmt.Errorf("memory: read how often a word is used: %w", err)
		}
		counts[word] = Uses(quarters)
	}
	if err := lines.Err(); err != nil {
		return nil, fmt.Errorf("memory: read the word list: %w", err)
	}
	return NewFixer(counts, protected), nil
}
