package main

import (
	"strings"
	"unicode/utf8"

	"proofreader/internal/memory"
)

type checker func(words []string) (map[string]bool, error)

var contractions = []string{"n't", "'re", "'ve", "'ll", "'m", "'d"}

const (
	shortestTypo = 3
	dominance    = 100
)

// build maps each misspelling to its only fix, or to "" for a word that is right both with and without the accent.
func build(portuguese []string, counts map[string]int, english, typos []string, pt checker) (map[string]string, error) {
	accented := map[string][]string{}
	var candidates []string
	listed := map[string]bool{}
	for _, word := range portuguese {
		listed[word] = true
		if letters(word) && utf8.RuneCountInString(word) > 1 && memory.Bare(word) != word {
			candidates = append(candidates, word, title(word))
		}
	}
	real, err := pt(candidates)
	if err != nil {
		return nil, err
	}
	proper := map[string]bool{}
	for i := 0; i < len(candidates); i += 2 {
		word := candidates[i]
		if !real[word] && !real[candidates[i+1]] {
			continue
		}
		proper[word] = !real[word]
		bare := memory.Bare(word)
		accented[bare] = append(accented[bare], word)
	}

	contracted := map[string]string{}
	for _, word := range english {
		for _, suffix := range contractions {
			if stem, found := strings.CutSuffix(word, suffix); found {
				bare := strings.ToLower(stem + strings.ReplaceAll(suffix, "'", ""))
				if letters(bare) && len(bare) > 1 {
					contracted[bare] = word
				}
			}
		}
	}

	misspelled := map[string]string{}
	for _, line := range typos {
		wrong, right, found := strings.Cut(line, "->")
		if found && !strings.Contains(right, ",") && letters(wrong) && letters(strings.ReplaceAll(right, "'", "")) &&
			utf8.RuneCountInString(wrong) >= shortestTypo && !listed[wrong] {
			misspelled[strings.ToLower(wrong)] = right
		}
	}

	var wrong []string
	for word := range accented {
		wrong = append(wrong, word, title(word))
	}
	for word := range contracted {
		wrong = append(wrong, word, title(word))
	}
	for word := range misspelled {
		wrong = append(wrong, word, title(word))
	}
	inPortuguese, err := pt(wrong)
	if err != nil {
		return nil, err
	}
	inEnglish := map[string]bool{}
	for _, word := range english {
		inEnglish[word] = true
	}
	exists := func(word string) bool { return inPortuguese[word] || inEnglish[word] }

	entries := map[string]string{}
	for bare, fix := range misspelled {
		if !exists(bare) && !exists(title(bare)) {
			entries[bare] = fix
		}
	}
	for bare, fix := range contracted {
		if !exists(bare) {
			entries[bare] = fix
		}
	}
	for bare, words := range accented {
		name := false
		for _, word := range words {
			name = name || proper[word]
		}
		switch {
		case exists(bare) || !dominant(words, counts):
			entries[bare] = ""
		case name && (inEnglish[title(bare)] || inPortuguese[title(bare)]):
			entries[bare] = ""
		default:
			entries[bare] = top(words, counts)
		}
	}
	return entries, nil
}

// top is the most used of the accented words.
func top(words []string, counts map[string]int) string {
	best := words[0]
	for _, word := range words[1:] {
		if counts[word] > counts[best] {
			best = word
		}
	}
	return best
}

// dominant says whether one accented word is used so much more than the others that they can be left out.
func dominant(words []string, counts map[string]int) bool {
	best := top(words, counts)
	for _, word := range words {
		if word != best && counts[word]*dominance > counts[best] {
			return false
		}
	}
	return true
}
