package check

import (
	"fmt"
	"strings"
	"unicode"
	"unicode/utf8"

	"proofreader/internal/memory"
)

var wordReasons = map[string]string{"pt-BR": "Grafia correta da palavra.", "en": "Correct spelling of the word."}

var typoReasons = map[string]string{"pt-BR": "Provável erro de digitação.", "en": "Likely a typing slip."}

// portugueseShare is how much of the other words must be Portuguese for a word to be fixed as one.
const portugueseShare = 0.4

// Words fixes, without the model, the words of each paragraph that were all but surely meant to be another, and leaves the rest to the check.
func (s *Service) Words(paragraphs []string, locale string) ([]Paragraph, error) {
	result := make([]Paragraph, len(paragraphs))
	for i, p := range paragraphs {
		issues, err := s.sure(p, locale)
		if err != nil {
			return nil, err
		}
		result[i] = Paragraph{Issues: issues}
	}
	return result, nil
}

func (s *Service) sure(text, locale string) ([]Issue, error) {
	issues := []Issue{}
	if s.Memory == nil {
		return issues, nil
	}
	tokens := memory.Tokens(text)
	lower := make([]string, len(tokens))
	for i, span := range tokens {
		lower[i] = strings.ToLower(text[span[0]:span[1]])
	}
	words, err := s.Memory.Lookup(s.list(locale), lower)
	if err != nil {
		return nil, fmt.Errorf("check: look up the words: %w", err)
	}
	var unknown []string
	for _, word := range lower {
		if _, known := words[word]; !known {
			unknown = append(unknown, word)
		}
	}
	typos, err := s.Memory.Typos(s.list(locale), unknown)
	if err != nil {
		return nil, fmt.Errorf("check: look for typos: %w", err)
	}
	for word, fix := range typos {
		words[word] = memory.Word{Suggestion: fix, Reason: typoReasons[locale]}
	}

	portuguese := 0
	isPortuguese := func(word string) bool {
		return s.Memory.Common(word) || s.Memory.Common(strings.ToLower(words[word].Suggestion))
	}
	for _, word := range lower {
		if isPortuguese(word) {
			portuguese++
		}
	}
	for i, span := range tokens {
		word, known := words[lower[i]]
		token := text[span[0]:span[1]]
		freedom := mayTouch(text, span)
		if !known || freedom == nothing || (freedom == accentsOnly && (s.Memory.Name(lower[i]) || !sameLetters(token, word.Suggestion))) {
			continue
		}
		if word.Kind == "" {
			others, own := len(tokens)-1, 0
			if isPortuguese(lower[i]) {
				own = 1
			}
			inPortuguese := locale == "pt-BR"
			if others > 0 {
				inPortuguese = float64(portuguese-own) >= portugueseShare*float64(others)
			}
			if s.Memory.Common(strings.ToLower(word.Suggestion)) != inPortuguese {
				continue
			}
		}
		reason := word.Reason
		if reason == "" {
			reason = wordReasons[locale]
		}
		issues = append(issues, Issue{
			Start:      units(text[:span[0]]),
			End:        units(text[:span[1]]),
			Original:   token,
			Suggestion: sameCase(token, word.Suggestion),
			Kind:       "spelling",
			Reason:     reason,
		})
	}
	return issues, nil
}

// What may be fixed in a token without asking.
const (
	nothing = iota
	accentsOnly
	anything
)

// mayTouch says how much of a token may be fixed: nothing of what reads as a name, an acronym, a tag or a piece of code, and only the missing accents of the first word of a sentence, which may be a name too.
func mayTouch(text string, span [2]int) int {
	token := text[span[0]:span[1]]
	first, size := utf8.DecodeRuneInString(token)
	if rest := token[size:]; rest == "" || rest != strings.ToLower(rest) || inAddress(text, span) || byApostrophe(text, span) {
		return nothing
	}
	before, _ := utf8.DecodeLastRuneInString(text[:span[0]])
	after, _ := utf8.DecodeRuneInString(text[span[1]:])
	if strings.ContainsRune("@#-_$\\\u00ad", before) || strings.ContainsRune("-_(\u00ad", after) || unicode.IsDigit(before) || unicode.IsDigit(after) {
		return nothing
	}
	switch {
	case !unicode.IsUpper(first):
		return anything
	case startsSentence(text[:span[0]]):
		return accentsOnly
	}
	return nothing
}

// sameLetters says whether a fix only adds accents or an apostrophe to a token without any.
func sameLetters(token, fix string) bool {
	plain := func(word string) string {
		return memory.Bare(strings.ToLower(strings.NewReplacer("'", "", "’", "").Replace(word)))
	}
	return strings.ToLower(token) == plain(fix)
}

// startsSentence says whether what comes next opens a sentence.
func startsSentence(before string) bool {
	trimmed := strings.TrimRightFunc(before, unicode.IsSpace)
	if trimmed == "" || strings.ContainsRune(before[len(trimmed):], '\n') {
		return true
	}
	last, _ := utf8.DecodeLastRuneInString(trimmed)
	return strings.ContainsRune(".!?…", last)
}

// byApostrophe says whether a run of letters is only a piece of a word such as "wasn't".
func byApostrophe(text string, span [2]int) bool {
	before, _ := utf8.DecodeLastRuneInString(text[:span[0]])
	after, _ := utf8.DecodeRuneInString(text[span[1]:])
	return before == '\'' || before == '’' || after == '\'' || after == '’'
}
