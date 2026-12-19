package words

import (
	"slices"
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

// token is a word of a text, with its fix as if the text were in Portuguese and the languages it reads as.
type token struct {
	span       [2]int
	text, word string
	fix        string
	listed     bool
	portuguese bool
	english    bool
}

// tokens finds the words of a text, with the fix of each but those the person turned down, as if the text were in Portuguese.
func (l *Lists) tokens(text string, declined func(word string) bool) []token {
	spans := memory.Tokens(text)
	all := make([]token, len(spans))
	for i, span := range spans {
		this := token{span: span, text: text[span[0]:span[1]], word: strings.ToLower(text[span[0]:span[1]])}
		this.fix, this.listed = l.dictionary[this.word]
		switch {
		case declined(this.word):
			this.fix, this.listed = "", true
		case !this.listed && l.english.counts[this.word] == 0:
			this.fix, _ = l.fixer.Fix(this.word)
		case l.Never(this.word, this.fix):
			this.fix = ""
		}
		fix := strings.ToLower(this.fix)
		this.portuguese = l.common(this.word) || l.common(fix)
		this.english = l.english.counts[this.word] > 0 || (this.listed && l.english.counts[fix] > 0)
		all[i] = this
	}
	return all
}

// spanish are common words of Spanish that neither Portuguese nor English has.
var spanish = map[string]bool{"el": true, "los": true, "las": true, "una": true, "unas": true, "y": true, "del": true, "con": true, "pero": true, "muy": true, "también": true, "usted": true,
	"ustedes": true, "ellos": true, "nosotros": true, "fue": true, "hasta": true, "según": true, "cuando": true, "aunque": true, "hoy": true}

// tongues says, for each word of a text, the language most of the others are in, or nil when it is neither or in Spanish.
func (l *Lists) tongues(text string, all []token, locale string) []*language {
	out := make([]*language, len(all))
	portuguese, english, foreign := 0, 0, 0
	for _, this := range all {
		if this.portuguese {
			portuguese++
		}
		if this.english {
			english++
		}
		if spanish[this.word] && !strings.HasSuffix(text[:this.span[0]], "-") {
			foreign++
		}
	}
	if foreign > 0 && 20*foreign >= len(all) {
		return out
	}
	for i, this := range all {
		others, inPortuguese, inEnglish := len(all)-1, portuguese, english
		if this.portuguese {
			inPortuguese--
		}
		if this.english {
			inEnglish--
		}
		surely := true
		if l.english.counts[this.word] > 0 {
			surely = 5*inPortuguese >= 3*others && inPortuguese >= 2*inEnglish
		}
		switch {
		case others == 0 && locale == "pt-BR", others > 0 && 5*inPortuguese >= 2*others && (inPortuguese > inEnglish || (inPortuguese == inEnglish && locale == "pt-BR")) && surely:
			out[i] = Portuguese
		case 5*inEnglish >= 3*others:
			out[i] = English
		}
	}
	return out
}

// fixIn is the fix of a word for a text in a language.
func (l *Lists) fixIn(tongue *language, this token) (fix string, typo bool) {
	lower := strings.ToLower(this.fix)
	switch {
	case tongue == Portuguese && l.common(lower):
		return this.fix, !this.listed
	case tongue == English && l.english.counts[this.word] > 0:
		return "", false
	case tongue == English && !this.listed:
		fix, _ = l.english.Fix(this.word)
		return fix, true
	case tongue == English && (!l.common(lower) || l.english.counts[lower] > 0):
		return this.fix, false
	}
	return "", false
}

// Sure returns the words of a text that were all but surely meant to be another, but those the person turned down. A word is only fixed in the language of the text.
func (l *Lists) Sure(text, locale string, declined func(word string) bool) []Fix {
	all := l.tokens(text, declined)
	tongues := l.tongues(text, all, locale)
	fixes := []Fix{}
	for i, this := range all {
		freedom := mayTouch(text, this.span)
		if freedom == nothing {
			continue
		}
		fix, typo := l.fixIn(tongues[i], this)
		if fix == "" || (freedom == accentsOnly && ((tongues[i] == Portuguese && l.fixer.protected[this.word]) || !sameLetters(this.text, fix))) {
			continue
		}
		fixes = append(fixes, Fix{
			Start:      memory.Units(text[:this.span[0]]),
			End:        memory.Units(text[:this.span[1]]),
			Original:   this.text,
			Suggestion: memory.SameCase(this.text, fix),
			Typo:       typo,
		})
	}
	return fixes
}

// common says whether a lowercase word, or every one of those a fix puts in its place, is one of the frequent Portuguese words.
func (l *Lists) common(word string) bool {
	if l.fixer.counts[word] > 0 {
		return true
	}
	pieces := strings.FieldsFunc(word, func(r rune) bool { return r == ' ' || r == '-' })
	return len(pieces) > 1 && !slices.ContainsFunc(pieces, func(piece string) bool {
		return l.fixer.counts[piece] == 0 && !(utf8.RuneCountInString(piece) == 1 && strings.Contains(Portuguese.alone, piece))
	})
}

// What may be fixed in a token without asking.
const (
	nothing = iota
	accentsOnly
	anything
)

// mayTouch says how much of a token may be fixed: nothing of a name, acronym, tag or code, and only the accents of the first word of a sentence.
func mayTouch(text string, span [2]int) int {
	token := text[span[0]:span[1]]
	first, size := utf8.DecodeRuneInString(token)
	if rest := token[size:]; rest == "" || rest != strings.ToLower(rest) || memory.InAddress(text, span) || byApostrophe(text, span) {
		return nothing
	}
	before, _ := utf8.DecodeLastRuneInString(text[:span[0]])
	after, _ := utf8.DecodeRuneInString(text[span[1]:])
	if strings.ContainsRune("@#-_$\\\u00ad\u200b\ufeff", before) || strings.ContainsRune("-_(\u00ad\u200b\ufeff", after) || unicode.IsDigit(before) || unicode.IsDigit(after) {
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
