package words

import (
	"strings"
	"unicode"
	"unicode/utf8"

	"proofreader/internal/memory"
)

// Fix is a word to put in place of another. Start and End count UTF-16 code units; Typo tells a slip undone from an entry of the dictionary.
type Fix struct {
	Start, End int
	Original   string
	Suggestion string
	Typo       bool
}

// Never says whether putting a suggestion in place of a text would write a word that only the person may write: one of the list that the text does not have.
func (l *Lists) Never(original, suggestion string) bool {
	original, suggestion = strings.ToLower(original), strings.ToLower(suggestion)
	had := map[string]bool{}
	for _, span := range memory.Tokens(original) {
		had[original[span[0]:span[1]]] = true
	}
	for _, span := range memory.Tokens(suggestion) {
		if word := suggestion[span[0]:span[1]]; l.never[word] && !had[word] {
			return true
		}
	}
	return false
}

// fixOf is what a lowercase word was all but surely meant to be, or nothing, and whether it takes undoing a slip.
func (l *Lists) fixOf(word string) (string, bool) {
	if fix, listed := l.dictionary[word]; listed {
		if fix == "" || l.Never(word, fix) {
			return "", false
		}
		return fix, false
	}
	return l.fixer.Fix(word)
}

// Sure returns the words of a text that were all but surely meant to be another, but those the person turned down. A word is only fixed in the language of the text: Portuguese when two in five of the other words are.
func (l *Lists) Sure(text, locale string, declined func(word string) bool) []Fix {
	tokens := memory.Tokens(text)
	type found struct {
		word, fix        string
		typo, portuguese bool
	}
	all := make([]found, len(tokens))
	portuguese := 0
	for i, span := range tokens {
		word := strings.ToLower(text[span[0]:span[1]])
		all[i].word = word
		if !declined(word) {
			all[i].fix, all[i].typo = l.fixOf(word)
		}
		if l.common(word) || l.common(strings.ToLower(all[i].fix)) {
			all[i].portuguese = true
			portuguese++
		}
	}
	fixes := []Fix{}
	for i, span := range tokens {
		this := all[i]
		token := text[span[0]:span[1]]
		if this.fix == "" {
			continue
		}
		switch mayTouch(text, span) {
		case nothing:
			continue
		case accentsOnly:
			if l.fixer.protected[this.word] || !sameLetters(token, this.fix) {
				continue
			}
		}
		others, theirs := len(tokens)-1, portuguese
		if this.portuguese {
			theirs--
		}
		inPortuguese := locale == "pt-BR"
		if others > 0 {
			inPortuguese = 5*theirs >= 2*others
		}
		if l.common(strings.ToLower(this.fix)) != inPortuguese {
			continue
		}
		fixes = append(fixes, Fix{
			Start:      memory.Units(text[:span[0]]),
			End:        memory.Units(text[:span[1]]),
			Original:   token,
			Suggestion: memory.SameCase(token, this.fix),
			Typo:       this.typo,
		})
	}
	return fixes
}

// common says whether a lowercase word is one of the frequent Portuguese words.
func (l *Lists) common(word string) bool {
	return l.fixer.counts[word] > 0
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
	if rest := token[size:]; rest == "" || rest != strings.ToLower(rest) || memory.InAddress(text, span) || byApostrophe(text, span) {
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
		return Bare(strings.ToLower(strings.NewReplacer("'", "", "’", "").Replace(word)))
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
