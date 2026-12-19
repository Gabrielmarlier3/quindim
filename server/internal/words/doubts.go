package words

import (
	"path/filepath"
	"slices"
	"strings"
	"unicode/utf8"

	"proofreader/internal/memory"
)

const (
	mostOptions   = 3
	shortestDoubt = 4
	commonOption  = 50
	optionsWithin = 5 * one / 2
	fewUnknown    = 2
	unknownShare  = 4
)

// Doubt is a word that no list knows, with what it may have been meant to be, the likeliest first. Start and End count UTF-16 code units.
type Doubt struct {
	Start, End int
	Original   string
	Options    []string
}

// Doubter finds the words that are in no list, for the person to choose what they were meant to be.
type Doubter struct {
	lists               *Lists
	portuguese, english *Known
}

// OpenDoubter reads the full lists that gendict wrote to a folder.
func OpenDoubter(lists *Lists, folder string) (*Doubter, error) {
	portuguese, err := OpenKnown(filepath.Join(folder, "portuguese.pack"))
	if err != nil {
		return nil, err
	}
	english, err := OpenKnown(filepath.Join(folder, "english.pack"))
	if err != nil {
		return nil, err
	}
	return &Doubter{lists: lists, portuguese: portuguese, english: english}, nil
}

// Doubts returns the words of a text that are in no list and look like listed ones; none when too many are unknown, for it is in another language.
func (d *Doubter) Doubts(text, locale string, declined func(word string) bool) []Doubt {
	all := d.lists.tokens(text, declined)
	tongues := d.lists.tongues(text, all, locale)
	doubts := []Doubt{}
	unknown := 0
	for i, this := range all {
		if d.knows(this) || (tongues[i] == English && Bare(this.word) != this.word) {
			continue
		}
		unknown++
		if mayTouch(text, this.span) != anything || utf8.RuneCountInString(this.word) < shortestDoubt || noise(this.word) || tongues[i] == nil {
			continue
		}
		if fix, _ := d.lists.fixIn(tongues[i], this); fix != "" {
			continue
		}
		known, fixer := d.portuguese, d.lists.fixer
		if tongues[i] == English {
			known, fixer = d.english, d.lists.english
		}
		if (this.span[1] == len(text) && known.Begins(this.word)) || fixer.grown(Bare(this.word)) || fixer.made(this.word) {
			continue
		}
		if options := fixer.options(this.word); len(options) > 0 {
			doubts = append(doubts, Doubt{
				Start:    memory.Units(text[:this.span[0]]),
				End:      memory.Units(text[:this.span[1]]),
				Original: this.text,
				Options:  options,
			})
		}
	}
	if unknown > fewUnknown && unknown*unknownShare > len(all) {
		return []Doubt{}
	}
	return doubts
}

// knows says whether some list has a word, whatever the language.
func (d *Doubter) knows(this token) bool {
	return (this.listed && this.fix == "") || d.portuguese.Has(this.word) || d.english.Has(this.word)
}

// noise says whether a word is not one to look up: an abbreviation without vowels, a laugh or a cry.
func noise(word string) bool {
	bare := []rune(Bare(word))
	different := map[rune]bool{}
	for i, letter := range bare {
		different[letter] = true
		if i > 1 && letter == bare[i-1] && letter == bare[i-2] {
			return true
		}
	}
	return !strings.ContainsAny(string(bare), "aeiouy") || (len(bare) > 4 && len(different) < 3)
}

// options are the frequent words an unknown one is closest to, and the two it may be without the space between them, the likeliest first.
func (f *Fixer) options(word string) []string {
	type option struct {
		word  string
		score int
	}
	var close []option
	look := func(cost, floor int) {
		close = close[:0]
		f.within([]rune(Bare(word)), cost, floor, func(candidate string, _ path, score int) bool {
			if f.counts[candidate] >= commonOption && !f.never[candidate] {
				close = append(close, option{candidate, score})
			}
			return true
		})
		if apart, uses := f.apart(word); uses > 0 {
			close = append(close, option{apart, scoreOf(uses) - perCost*missCost})
		}
		slices.SortFunc(close, func(a, b option) int {
			if a.score != b.score {
				return b.score - a.score
			}
			return strings.Compare(a.word, b.word)
		})
	}
	look(sureCost, 0)
	floor := 0
	if len(close) > 0 {
		floor = close[0].score - optionsWithin
	}
	look(rivalCost, floor)
	var out []string
	for _, o := range close {
		if len(out) == mostOptions || o.score < close[0].score-optionsWithin {
			break
		}
		out = append(out, o.word)
	}
	return out
}

// made says whether a word is put together from listed ones, in a language that makes words so.
func (f *Fixer) made(word string) bool {
	listed := func(piece string) bool { return len(piece) >= shortPiece && f.counts[piece] >= commonOption }
	if !f.language.compound {
		return false
	}
	for i := shortPiece; i <= len(word)-shortPiece; i++ {
		if listed(word[:i]) && listed(word[i:]) {
			return true
		}
	}
	for _, beginning := range f.language.beginnings {
		if rest, found := strings.CutPrefix(word, beginning); found && listed(rest) {
			return true
		}
	}
	for _, ending := range f.language.endings {
		if stem, found := strings.CutSuffix(word, ending); found && (listed(stem) || listed(stem+"e")) {
			return true
		}
	}
	return false
}

// apart is a word as two listed ones with the space it lacks, the split whose rarer word is the most used, and how often that one is, or 0.
func (f *Fixer) apart(word string) (string, int) {
	best, most := "", 0
	uses := func(piece string) int {
		length := utf8.RuneCountInString(piece)
		if f.never[piece] || (length == 1 && !strings.Contains(f.language.alone, piece)) || (length == 2 && f.language.strict) {
			return 0
		}
		return f.counts[piece]
	}
	for i := range word {
		if i == 0 {
			continue
		}
		if least := min(uses(word[:i]), uses(word[i:])); least >= gluedWords && least > most {
			best, most = word[:i]+" "+word[i:], least
		}
	}
	return best, most
}

// Own says whether an unlisted word is one of its own, for no frequent word a slip away is used much more.
func (f *Fixer) Own(word string, uses int) bool {
	own := true
	f.within([]rune(Bare(word)), sureCost, 0, func(candidate string, _ path, _ int) bool {
		own = candidate == word || f.counts[candidate] < uses*Rarer
		return own
	})
	return own
}
