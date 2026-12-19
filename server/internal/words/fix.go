package words

import (
	"math"
	"strings"
	"unicode/utf8"
)

const (
	// CommonEnough is how often a word must be used to be put in place of another.
	CommonEnough = 200
	// Rarer is how many times rarer than the right word a misspelling must be; one used more than that is a word of its own.
	Rarer = 10

	sureCost   = 13
	rivalCost  = 32
	partOf     = 50
	gluedWords = 500
	longMixUp  = 8
	shortPiece = 3
)

// A score is the logarithm of how often a word is used less what the slip costs, in billionths, so that every copy of the algorithm compares the same whole numbers.
const (
	one     = 1_000_000_000
	perCost = one / 5
)

func scoreOf(uses int) int {
	return int(math.Round(math.Log10(float64(uses)) * one))
}

// Scores lists the score of each step of how often a word is used, from the least to the most a list has.
func Scores() []int {
	scores := make([]int, 101)
	for quarters := range scores {
		scores[quarters] = scoreOf(Uses(quarters))
	}
	return scores
}

// What kinds of slip lead from a typed word to a listed one.
const (
	swapped = 1 << iota
	doubled
	halved
	mixedUp
	missed
	unsure
	kinds = 1<<iota - 1
)

// path is how a typed beginning became a listed one: its kinds of slip, how many and their cost, so that the cheaper path is the smaller number.
type path int

const (
	oneSlip  = path(kinds + 1)
	oneTenth = oneSlip << 8
)

func (p path) with(cost int, kind path) path {
	return (p + path(cost)*oneTenth + oneSlip) | kind
}

func (p path) cost() int  { return int(p / oneTenth) }
func (p path) slips() int { return int(p % oneTenth / oneSlip) }
func (p path) kind() path { return p & kinds }

// node is a letter of the tree of frequent words, with its first child, its next sibling, the words that end there and the most used one that goes on.
type node struct {
	letter rune
	child  int32
	next   int32
	words  []string
	longer int
	reach  int
}

// Fixer undoes a slip in a word, only when it is all but sure of what was meant.
type Fixer struct {
	language  *language
	counts    map[string]int
	protected map[string]bool
	never     map[string]bool
	nodes     []node
	longest   int
}

// NewFixer takes the language of the words, how often each frequent word is used, the other words to leave alone and those never to write.
func NewFixer(of *language, counts map[string]int, protected, never map[string]bool) *Fixer {
	f := &Fixer{language: of, counts: counts, protected: protected, never: never, nodes: make([]node, 1)}
	for word, count := range counts {
		at := int32(0)
		bare := []rune(Bare(word))
		for _, letter := range bare {
			f.nodes[at].longer = max(f.nodes[at].longer, count)
			next := f.step(at, letter)
			if next == 0 {
				next = int32(len(f.nodes))
				f.nodes = append(f.nodes, node{letter: letter, next: f.nodes[at].child})
				f.nodes[at].child = next
			}
			at = next
		}
		f.nodes[at].words = append(f.nodes[at].words, word)
		f.longest = max(f.longest, len(bare))
	}
	for i := range f.nodes {
		f.nodes[i].reach = scoreOf(max(f.nodes[i].longer, 1))
	}
	return f
}

// step is the child of a node for a letter, or 0.
func (f *Fixer) step(at int32, letter rune) int32 {
	next := f.nodes[at].child
	for next != 0 && f.nodes[next].letter != letter {
		next = f.nodes[next].next
	}
	return next
}

// find is the node a word without accents leads to, or 0.
func (f *Fixer) find(bare string) int32 {
	at := int32(0)
	for _, letter := range bare {
		if at = f.step(at, letter); at == 0 {
			return 0
		}
	}
	return at
}

// Fix returns the word a lowercase unknown one was all but surely meant to be.
func (f *Fixer) Fix(word string) (string, bool) {
	if f.counts[word] > 0 || f.protected[word] || f.glued(word) {
		return "", false
	}
	return f.Likely(word)
}

// Likely is Fix without knowing which words to leave alone, for gendict to find out which ones those are.
func (f *Fixer) Likely(word string) (string, bool) {
	typed := []rune(Bare(word))
	var best string
	var how path
	top := math.MinInt
	f.within(typed, sureCost, top, func(candidate string, by path, score int) bool {
		if candidate != word && (score > top || (score == top && candidate < best)) {
			best, how, top = candidate, by, score
		}
		return true
	})
	length := utf8.RuneCountInString(word)
	if f.language.strict && (len(word) != length || (how.kind()&mixedUp != 0 && (how.slips() > 1 || length < longMixUp))) {
		return "", false
	}
	ahead, allowed := lead(how, length)
	if !allowed || f.counts[best] < CommonEnough || f.never[best] || f.begins(typed) || f.grown(string(typed)) {
		return "", false
	}
	keeps := missed
	if f.language.strict {
		keeps |= mixedUp
	}
	if how.kind()&path(keeps) != 0 && !strings.HasSuffix(Bare(best), string(typed[len(typed)-1])) {
		return "", false
	}
	alone := true
	f.within(typed, rivalCost, top-ahead, func(candidate string, _ path, _ int) bool {
		alone = candidate == best || candidate == word
		return alone
	})
	if !alone {
		return "", false
	}
	return best, true
}

// lead is how far ahead of the others a word must be for a slip of some kind in a word of some length, and whether that slip may be undone there at all.
func lead(how path, length int) (int, bool) {
	shortest := 0
	switch kind := how.kind(); {
	case kind&unsure != 0:
		return 0, false
	case how.slips() == 0:
		return one, length >= 3
	case how.slips() > 1:
		shortest = 7
	case kind&(swapped|doubled) != 0:
		shortest = 4
	case kind&(halved|mixedUp) != 0:
		shortest = 5
	default:
		shortest = 6
	}
	if length < 6 {
		return 2 * one, length >= shortest
	}
	return one * 3 / 2, length >= shortest
}

// begins says whether a word is the beginning of a listed one, and so may just not be finished.
func (f *Fixer) begins(typed []rune) bool {
	at := f.find(string(typed))
	return len(typed) > 3 && at != 0 && f.nodes[at].longer >= partOf
}

// glued says whether a word is two listed ones without the space between them.
func (f *Fixer) glued(word string) bool {
	part := func(piece string) bool {
		if utf8.RuneCountInString(piece) == 1 {
			return strings.Contains(f.language.alone, piece)
		}
		return f.counts[piece] >= gluedWords
	}
	for i := range word {
		if i > 0 && part(word[:i]) && part(word[i:]) {
			return true
		}
	}
	return false
}

// grown says whether a word without accents is a listed one with an ending that any word can take, such as a diminutive, so no list has them all.
func (f *Fixer) grown(bare string) bool {
	for _, ending := range f.language.growths {
		stem, found := strings.CutSuffix(bare, ending)
		if !found || utf8.RuneCountInString(stem) < 3 {
			continue
		}
		for _, close := range f.language.closings {
			if at := f.find(stem + close); at != 0 {
				for _, word := range f.nodes[at].words {
					if f.counts[word] >= CommonEnough {
						return true
					}
				}
			}
		}
	}
	return false
}

// search is one walk down the tree, with a row of the distance table for each letter on the way, for words whose score is a floor or more.
type search struct {
	language *language
	counts   map[string]int
	nodes    []node
	typed    []rune
	extra    []path
	table    []path
	limit    path
	floor    int
	found    func(word string, how path, score int) bool
}

func (s *search) row(depth int) []path {
	width := len(s.typed) + 1
	return s.table[depth*width : (depth+1)*width]
}

// within calls found with each listed word no further than limit from a typed one without accents and scored floor or more, until it answers false.
func (f *Fixer) within(typed []rune, limit, floor int, found func(word string, how path, score int) bool) {
	if len(typed) == 0 || len(typed) > f.longest+rivalCost/mixUpCost {
		return
	}
	s := search{language: f.language, counts: f.counts, nodes: f.nodes, typed: typed, limit: path(limit+1) * oneTenth, floor: floor, found: found,
		extra: make([]path, len(typed)), table: make([]path, (f.longest+2)*(len(typed)+1))}
	for i, letter := range typed {
		switch {
		case (i > 0 && typed[i-1] == letter) || (i+1 < len(typed) && typed[i+1] == letter):
			s.extra[i] = path(0).with(doubleCost, doubled)
		case (i > 0 && nearKeys(letter, typed[i-1])) || (i+1 < len(typed) && nearKeys(letter, typed[i+1])):
			s.extra[i] = path(0).with(brushCost, unsure)
		default:
			s.extra[i] = path(0).with(strayCost, unsure)
		}
		s.row(0)[i+1] = plus(s.row(0)[i], s.extra[i])
	}
	s.visit(0, 1, 0)
}

// plus is one path followed by another.
func plus(a, b path) path {
	return (a &^ kinds) + (b &^ kinds) | a.kind() | b.kind()
}

// visit fills the row of each letter after the one at a node and goes on where a word may still be close and common enough; false once found asked to stop.
func (s *search) visit(at int32, depth int, previous rune) bool {
	above, row := s.row(depth-1), s.row(depth)
	for k := s.nodes[at].child; k != 0; k = s.nodes[k].next {
		here := &s.nodes[k]
		skip := path(0).with(missCost, missed)
		if here.letter == 'h' || here.letter == previous {
			skip = path(0).with(missHalf, halved)
		}
		skipLast := path(0).with(missEndCost, unsure)
		ending, starting := s.language.ending[here.letter], s.language.starting[here.letter]
		row[0] = plus(above[0], skip)
		whole, least := plus(above[0], skipLast), row[0]
		for i, letter := range s.typed {
			best := above[i]
			switch {
			case letter == here.letter:
			case nearKeys(letter, here.letter):
				best = best.with(nearCost, unsure)
			default:
				best = best.with(otherCost, unsure)
			}
			if i > 0 && letter == previous && letter != here.letter && s.typed[i-1] == here.letter {
				best = min(best, s.row(depth - 2)[i-1].with(swapCost, swapped))
			}
			for _, m := range ending {
				from := i + 1 - len(m.typed)
				if depth >= len(m.meant) && (len(m.meant) == 1 || m.meant[0] == previous) && holds(s.typed, from, m.typed) {
					best = min(best, s.row(depth - len(m.meant))[from].with(mixUpCost, mixedUp))
				}
			}
			whole = min(best, plus(whole, s.extra[i]), plus(above[i+1], skipLast))
			row[i+1] = min(best, plus(row[i], s.extra[i]), plus(above[i+1], skip))
			least = min(least, row[i+1])
			if i+1 < len(s.typed) && s.typed[i+1] == here.letter {
				least = min(least, above[i].with(swapCost, swapped))
			}
			for _, m := range starting {
				if holds(s.typed, i, m.typed) {
					least = min(least, above[i].with(mixUpCost, mixedUp))
				}
			}
		}
		if whole < s.limit {
			for _, word := range here.words {
				score := scoreOf(s.counts[word]) - perCost*max(whole.cost(), accentOnly)
				if score >= s.floor && !s.found(word, whole, score) {
					return false
				}
			}
		}
		if least < s.limit && here.reach-perCost*least.cost() >= s.floor && !s.visit(k, depth+1, here.letter) {
			return false
		}
	}
	return true
}
