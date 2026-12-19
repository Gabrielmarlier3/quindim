// Package words fixes, without any AI, the words that were all but surely meant to be another. It is what gendict builds the lists with and what the copies
// of the same algorithm in the extension and in the Android app must answer like.
package words

import (
	"bufio"
	"compress/gzip"
	"fmt"
	"maps"
	"math"
	"os"
	"path/filepath"
	"slices"
	"strconv"
	"strings"
)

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

// Lists is the dictionary of misspellings with a single fix, the frequent words, and the words that only the person may write.
type Lists struct {
	dictionary map[string]string
	fixer      *Fixer
	never      map[string]bool
}

// Open reads the lists that gendict wrote to a folder.
func Open(folder string) (*Lists, error) {
	never, err := OpenNever(filepath.Join(folder, "never.txt"))
	if err != nil {
		return nil, err
	}
	dictionary := map[string]string{}
	if err := unpack(filepath.Join(folder, "dictionary.pack"), func(line string) error {
		original, fix, _ := strings.Cut(line, "\t")
		dictionary[original] = fix
		return nil
	}); err != nil {
		return nil, err
	}
	counts, protected := map[string]int{}, map[string]bool{}
	word := ""
	if err := unpack(filepath.Join(folder, "words.pack"), func(line string) error {
		rest, uses, frequent := strings.Cut(line, "\t")
		if rest == "" || int(rest[0]-'A') > len(word) {
			return fmt.Errorf("the word after %q is broken", word)
		}
		word = word[:rest[0]-'A'] + rest[1:]
		if !frequent {
			protected[word] = true
			return nil
		}
		quarters, err := strconv.Atoi(uses)
		counts[word] = Uses(quarters)
		return err
	}); err != nil {
		return nil, err
	}
	return &Lists{dictionary: dictionary, fixer: NewFixer(counts, protected, never), never: never}, nil
}

// OpenNever reads the words, one per line, that nothing automatic may write.
func OpenNever(path string) (map[string]bool, error) {
	text, err := os.ReadFile(path)
	if err != nil {
		return nil, fmt.Errorf("words: read the never list: %w", err)
	}
	never := map[string]bool{}
	for _, word := range strings.Fields(string(text)) {
		never[word] = true
	}
	return never, nil
}

// unpack calls read with each line of a gzipped file.
func unpack(path string, read func(line string) error) error {
	file, err := os.Open(path)
	if err != nil {
		return fmt.Errorf("words: open a list: %w", err)
	}
	defer file.Close()
	zipped, err := gzip.NewReader(file)
	if err != nil {
		return fmt.Errorf("words: open %s: %w", path, err)
	}
	lines := bufio.NewScanner(zipped)
	for lines.Scan() {
		if err := read(lines.Text()); err != nil {
			return fmt.Errorf("words: read %s: %w", path, err)
		}
	}
	if err := lines.Err(); err != nil {
		return fmt.Errorf("words: read %s: %w", path, err)
	}
	return nil
}

// All returns, in order, the frequent words, the others to leave alone and the misspellings of the dictionary.
func (l *Lists) All() (frequent, protected, misspelled []string) {
	return slices.Sorted(maps.Keys(l.fixer.counts)), slices.Sorted(maps.Keys(l.fixer.protected)), slices.Sorted(maps.Keys(l.dictionary))
}
