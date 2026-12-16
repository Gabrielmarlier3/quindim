package main

import (
	"strconv"
	"strings"
	"unicode"
	"unicode/utf8"

	"proofreader/internal/memory"
)

var slang = []string{"aham", "uhum", "eita", "vish", "kkkk", "rsrs", "sdds", "prints", "deploy", "commit", "docker", "webhook", "endpoint", "backend", "frontend", "backoffice", "buildar", "commitar", "mergear", "printar", "deployar", "login", "logout", "wifi"}

var accented = map[rune]string{'a': "áàâã", 'e': "éê", 'i': "í", 'o': "óôõ", 'u': "úü", 'c': "ç"}

// guessable lists the frequent Portuguese words with their counts, and, without a count, the real words one of them would wrongly replace.
func guessable(portuguese []string, counts map[string]int, english []string, pt checker) (map[string]string, error) {
	var candidates []string
	for _, word := range portuguese {
		if letters(word) && utf8.RuneCountInString(word) > 1 {
			candidates = append(candidates, word, title(word))
		}
	}
	real, err := pt(candidates)
	if err != nil {
		return nil, err
	}
	known := map[string]int{}
	entries := map[string]string{}
	for i := 0; i < len(candidates); i += 2 {
		if word := candidates[i]; real[word] || real[candidates[i+1]] {
			known[word] = counts[word]
			entries[word] = strconv.Itoa(counts[word])
		}
	}

	guesser := memory.NewGuesser(known, nil)
	seen := map[string]bool{}
	var risky []string
	check := func(word string) {
		if seen[word] {
			return
		}
		seen[word] = true
		if _, changed := guesser.Guess(word); changed {
			risky = append(risky, word)
		}
	}
	for word := range known {
		slips(word, check)
		slips(memory.Bare(word), check)
	}
	for _, word := range append(english, slang...) {
		check(strings.ToLower(word))
	}

	asked := make([]string, 0, 2*len(risky))
	for _, word := range risky {
		asked = append(asked, word, title(word))
	}
	exists, err := pt(asked)
	if err != nil {
		return nil, err
	}
	other := map[string]bool{}
	for _, word := range append(english, slang...) {
		other[strings.ToLower(word)] = true
	}
	for _, word := range risky {
		if exists[word] || exists[title(word)] || other[word] {
			entries[word] = ""
		}
	}
	return entries, nil
}

// slips calls yield with each way of mistyping the word that the server would undo.
func slips(word string, yield func(string)) {
	runes := []rune(word)
	put := func(head []rune, middle []rune, tail []rune) {
		out := string(head) + string(middle) + string(tail)
		if !strings.ContainsFunc(out, func(r rune) bool { return !unicode.IsLetter(r) }) {
			yield(out)
		}
	}
	yield(memory.Bare(word))
	for i := 0; i <= len(runes); i++ {
		put(runes[:i], []rune{'h'}, runes[i:])
		if i == len(runes) {
			break
		}
		c := runes[i]
		put(runes[:i], []rune{c, c}, runes[i+1:])
		if c == 'h' || (i > 0 && runes[i-1] == c) {
			put(runes[:i], nil, runes[i+1:])
		}
		if i+1 < len(runes) && runes[i+1] != c {
			put(runes[:i], []rune{runes[i+1], c}, runes[i+2:])
		}
		for _, other := range "abcdefghijklmnopqrstuvwxyz" {
			if memory.SoundsLike(c, other) {
				put(runes[:i], []rune{other}, runes[i+1:])
			}
		}
		for _, other := range accented[c] {
			put(runes[:i], []rune{other}, runes[i+1:])
		}
	}
}
