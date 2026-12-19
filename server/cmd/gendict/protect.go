package main

import (
	"errors"
	"iter"
	"maps"
	"slices"
	"strings"
	"sync"
	"unicode/utf8"

	"proofreader/internal/words"
)

const fewestUses = 20

var slang = []string{"aham", "uhum", "eita", "vish", "kkkk", "rsrs", "sdds", "prints", "deploy", "commit", "docker", "webhook", "endpoint", "backend", "frontend", "backoffice", "buildar", "commitar", "mergear", "printar", "deployar", "login", "logout", "wifi"}

var accented = map[rune]string{'a': "áàâã", 'e': "éê", 'i': "í", 'o': "óôõ", 'u': "úü"}

var nasal = []struct{ bare, written string }{{"ao", "ão"}, {"aos", "ãos"}, {"oes", "ões"}, {"aes", "ães"}, {"ae", "ãe"}}

// frequent returns the Portuguese words used often enough to be told apart from a typo, with their counts rounded as the server reads them.
func frequent(counts map[string]int, pt checker) (map[string]int, error) {
	var often []string
	for word, count := range counts {
		if count >= fewestUses && letters(word) && utf8.RuneCountInString(word) > 1 {
			often = append(often, word)
		}
	}
	real, err := pt(func(yield func(string) bool) {
		for _, word := range often {
			if !yield(title(word)) {
				return
			}
		}
	})
	if err != nil {
		return nil, err
	}
	known := map[string]int{}
	for _, word := range often {
		if real[title(word)] {
			known[word] = words.Uses(words.Quarters(counts[word]))
		}
	}
	return known, nil
}

// protect returns the words the server would take for a slip in a frequent one though they are words of their own: those of a dictionary, those of the lists given and those used too often for a slip.
func protect(known, counts map[string]int, never map[string]bool, pt, en checker, jobs int, lists ...[]string) (map[string]bool, error) {
	fixer := words.NewFixer(known, nil, never)
	slips := map[string]bool{}
	for word, count := range known {
		if count >= words.CommonEnough {
			words.Slips(word, func(typed string) { slips[typed] = true })
		}
	}
	typos := slices.Collect(maps.Keys(slips))
	slips = nil

	real := map[string]bool{}
	for _, list := range append(lists, slang) {
		for _, word := range list {
			real[strings.ToLower(word)] = true
		}
	}
	for _, ask := range []struct {
		check     checker
		spellings func(string) iter.Seq[string]
	}{{pt, spellings}, {en, func(word string) iter.Seq[string] { return slices.Values([]string{word}) }}} {
		if err := split(ask.check, typos, ask.spellings, jobs, real); err != nil {
			return nil, err
		}
	}

	protected := map[string]bool{}
	var mu sync.Mutex
	every(slices.Collect(maps.Keys(real)), jobs, func(word string) {
		if _, sure := fixer.Likely(word); sure && known[word] == 0 {
			mu.Lock()
			protected[word] = true
			mu.Unlock()
		}
	})
	every(slices.Collect(maps.Keys(counts)), jobs, func(word string) {
		if fix, sure := fixer.Likely(word); sure && known[word] == 0 && ownWord(word, fix, counts) {
			mu.Lock()
			protected[word] = true
			mu.Unlock()
		}
	})
	return protected, nil
}

// ownWord says whether a word is used too much, next to the one it looks like, to be a slip in it.
func ownWord(word, fix string, counts map[string]int) bool {
	return counts[word]*words.Rarer > counts[fix]
}

// every calls do with each word, in as many goroutines as jobs.
func every(all []string, jobs int, do func(string)) {
	var group sync.WaitGroup
	for job := range jobs {
		group.Go(func() {
			for i := job; i < len(all); i += jobs {
				do(all[i])
			}
		})
	}
	group.Wait()
}

// split asks a dictionary about the spellings of each word, a share of the words in each of so many processes, and adds to real those it takes, in capitals so that names and acronyms are taken too.
func split(check checker, typos []string, spellings func(string) iter.Seq[string], jobs int, real map[string]bool) error {
	var group sync.WaitGroup
	var mu sync.Mutex
	var failed error
	for job := range jobs {
		group.Go(func() {
			accepted, err := check(func(yield func(string) bool) {
				for i := job; i < len(typos); i += jobs {
					for spelling := range spellings(typos[i]) {
						if !yield(strings.ToUpper(spelling)) {
							return
						}
					}
				}
			})
			mu.Lock()
			defer mu.Unlock()
			failed = errors.Join(failed, err)
			for word := range accepted {
				real[strings.ToLower(word)] = true
			}
		})
	}
	group.Wait()
	return failed
}

// spellings lists a word typed without accents and the ways to write it: with or without a nasal ending, each cedilla and one accent more.
func spellings(word string) iter.Seq[string] {
	return func(yield func(string) bool) {
		endings := []string{word}
		for _, ending := range nasal {
			if stem, found := strings.CutSuffix(word, ending.bare); found {
				endings = append(endings, stem+ending.written)
			}
		}
		for _, ending := range endings {
			for _, written := range cedillas(ending) {
				letters := []rune(written)
				if !yield(written) {
					return
				}
				for i, letter := range letters {
					for _, accent := range accented[letter] {
						letters[i] = accent
						if !yield(string(letters)) {
							return
						}
					}
					letters[i] = letter
				}
			}
		}
	}
}

// cedillas lists a word with each choice of its letters c written with a cedilla.
func cedillas(word string) []string {
	at := strings.IndexByte(word, 'c')
	if at < 0 {
		return []string{word}
	}
	var out []string
	for _, rest := range cedillas(word[at+1:]) {
		out = append(out, word[:at+1]+rest, word[:at]+"ç"+rest)
	}
	return out
}
