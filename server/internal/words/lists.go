// Package words fixes the words that were all but surely meant to be another, without any AI; its copies in the clients must answer alike.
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

// Lists is the dictionary of misspellings with a single fix, the frequent words of each language, and the words that only the person may write.
type Lists struct {
	dictionary map[string]string
	fixer      *Fixer
	english    *Fixer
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
	fixer, err := openFixer(Portuguese, filepath.Join(folder, "words.pack"), never)
	if err != nil {
		return nil, err
	}
	english, err := openFixer(English, filepath.Join(folder, "english.pack"), never)
	if err != nil {
		return nil, err
	}
	return &Lists{dictionary: dictionary, fixer: fixer, english: english, never: never}, nil
}

// openFixer reads the frequent words of a language and the others to leave alone.
func openFixer(of *language, path string, never map[string]bool) (*Fixer, error) {
	counts, protected := map[string]int{}, map[string]bool{}
	word := ""
	if err := unpack(path, func(line string) error {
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
	return NewFixer(of, counts, protected, never), nil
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

// Words is what a language has to make texts up from, in order: its frequent words and the others to leave alone.
type Words struct {
	Frequent, Protected []string
	Slips               func(word string, yield func(typed string))
}

// All returns the words of Portuguese and of English, and the misspellings of the dictionary in order.
func (l *Lists) All() (portuguese, english Words, misspelled []string) {
	of := func(f *Fixer) Words {
		return Words{slices.Sorted(maps.Keys(f.counts)), slices.Sorted(maps.Keys(f.protected)), f.language.Slips}
	}
	return of(l.fixer), of(l.english), slices.Sorted(maps.Keys(l.dictionary))
}
