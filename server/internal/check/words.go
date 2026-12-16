package check

import (
	"fmt"
	"strings"
	"unicode"
	"unicode/utf8"

	"proofreader/internal/memory"
)

var wordReasons = map[string]string{"pt-BR": "Grafia correta da palavra.", "en": "Correct spelling of the word."}

var guessReasons = map[string]string{"pt-BR": "Provável erro de digitação.", "en": "Likely a typing slip."}

// Words fixes, without the model, the words of each paragraph that have only one possible fix, or one far likelier than any other.
func (s *Service) Words(paragraphs []string, locale string) ([]Paragraph, error) {
	result := make([]Paragraph, len(paragraphs))
	for i, p := range paragraphs {
		result[i] = Paragraph{Issues: []Issue{}}
		if s.Memory == nil {
			continue
		}
		var spans [][2]int
		var lower []string
		for _, span := range memory.Tokens(p) {
			if utf8.RuneCountInString(p[span[0]:span[1]]) < 2 || inAddress(p, span) || byApostrophe(p, span) {
				continue
			}
			spans = append(spans, span)
			lower = append(lower, strings.ToLower(p[span[0]:span[1]]))
		}
		words, err := s.Memory.Lookup(s.list(locale), lower)
		if err != nil {
			return nil, fmt.Errorf("check: look up the words: %w", err)
		}
		var unknown []string
		for k, span := range spans {
			if _, known := words[lower[k]]; !known && mayGuess(p, span) {
				unknown = append(unknown, lower[k])
			}
		}
		guesses, err := s.Memory.Guess(s.list(locale), unknown)
		if err != nil {
			return nil, fmt.Errorf("check: guess the words: %w", err)
		}
		for k, span := range spans {
			word, known := words[lower[k]]
			if !known {
				fix, guessed := guesses[lower[k]]
				if !guessed || !mayGuess(p, span) {
					continue
				}
				word = memory.Word{Suggestion: fix, Reason: guessReasons[locale]}
			}
			token := p[span[0]:span[1]]
			reason := word.Reason
			if reason == "" {
				reason = wordReasons[locale]
			}
			result[i].Issues = append(result[i].Issues, Issue{
				Start:      units(p[:span[0]]),
				End:        units(p[:span[1]]),
				Original:   token,
				Suggestion: sameCase(token, word.Suggestion),
				Kind:       "spelling",
				Reason:     reason,
			})
		}
	}
	return result, nil
}

// mayGuess says whether a token reads as an ordinary word, not a name, an acronym, a tag or a piece of code.
func mayGuess(text string, span [2]int) bool {
	token := text[span[0]:span[1]]
	first, size := utf8.DecodeRuneInString(token)
	if rest := token[size:]; rest != strings.ToLower(rest) {
		return false
	}
	before, _ := utf8.DecodeLastRuneInString(text[:span[0]])
	after, _ := utf8.DecodeRuneInString(text[span[1]:])
	if strings.ContainsRune("@#-_$\\", before) || strings.ContainsRune("-_(", after) || unicode.IsDigit(before) || unicode.IsDigit(after) {
		return false
	}
	return !unicode.IsUpper(first) || startsSentence(text[:span[0]])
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
