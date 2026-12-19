package main

import (
	"iter"
	"slices"
	"strings"
	"unicode/utf8"

	"proofreader/internal/words"
)

type checker func(words iter.Seq[string]) (map[string]bool, error)

var contractions = []string{"n't", "'re", "'ve", "'ll", "'m", "'d"}

// shortTypos are the misspellings of three letters that are no abbreviation, name or word of another language.
var shortTypos = strings.Fields("teh hte tge tje tne tbe thq yhe adn hsa hda hsi yuo oyu yur wth whn nwe ect dne edn otu tey wew")

const (
	shortestTypo = 4
	dominance    = 100
)

// build maps each misspelling to its only fix, or to "" for a word to leave alone; the two lists kept by hand have the last word.
func build(portuguese []string, counts map[string]int, english, typos, hardly, mistakes []string, pt checker) (map[string]string, error) {
	accented := map[string][]string{}
	var candidates []string
	listed := map[string]bool{}
	for _, word := range portuguese {
		listed[word] = true
		if letters(word) && utf8.RuneCountInString(word) > 1 && words.Bare(word) != word {
			candidates = append(candidates, word, title(word))
		}
	}
	real, err := pt(slices.Values(candidates))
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
		bare := words.Bare(word)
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
			(utf8.RuneCountInString(wrong) >= shortestTypo || slices.Contains(shortTypos, wrong)) && !listed[wrong] {
			misspelled[strings.ToLower(wrong)] = right
		}
	}

	var wrong []string
	for word := range accented {
		wrong = append(wrong, word, title(word), strings.ToUpper(word))
	}
	for word := range contracted {
		wrong = append(wrong, word, title(word))
	}
	for word := range misspelled {
		wrong = append(wrong, word, title(word), strings.ToUpper(word))
	}
	inPortuguese, err := pt(slices.Values(wrong))
	if err != nil {
		return nil, err
	}
	inEnglish := map[string]bool{}
	for _, word := range english {
		inEnglish[word] = true
	}
	exists := func(word string) bool { return inPortuguese[word] || inEnglish[word] }
	name := func(word string) bool { return inPortuguese[title(word)] || inPortuguese[strings.ToUpper(word)] }

	entries := map[string]string{}
	for bare, fix := range misspelled {
		if !exists(bare) && !exists(title(bare)) && !name(bare) && (counts[fix] == 0 || !ownWord(bare, fix, counts)) {
			entries[bare] = fix
		}
	}
	for bare, fix := range contracted {
		if !exists(bare) {
			entries[bare] = fix
		}
	}
	for bare, spellings := range accented {
		fix := top(spellings, counts)
		if exists(bare) || name(bare) || ownWord(bare, fix, counts) || !dominant(spellings, counts) || (proper[fix] && inEnglish[title(bare)]) {
			fix = ""
		}
		entries[bare] = fix
	}
	for _, word := range hardly {
		entries[words.Bare(word)] = word
	}
	for _, line := range mistakes {
		wrong, right, _ := strings.Cut(line, "\t")
		entries[wrong] = right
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
