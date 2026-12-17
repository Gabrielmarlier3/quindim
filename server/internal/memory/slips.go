package memory

import (
	"math"
	"strings"
)

const alphabet = "abcdefghijklmnopqrstuvwxyz"

// How unlikely each slip is, in tenths.
const (
	accentOnly  = 2
	swapCost    = 5
	mixUpCost   = 6
	doubleCost  = 7
	missHalf    = 8
	nearCost    = 10
	brushCost   = 12
	missCost    = 13
	missEndCost = 20
	strayCost   = 20
	otherCost   = 30
)

// mixUp is a way of writing a sound in Portuguese taken for another, without accents.
type mixUp struct {
	typed, meant []rune
}

// mixUps come mostly from the replacement pairs of the Portuguese dictionary of LanguageTool.
var mixUps = func() []mixUp {
	var out []mixUp
	for _, pair := range strings.Fields(`ch>x x>ch ss>c c>ss sc>c c>sc xc>c c>xc ss>sc sc>ss s>ss ss>s s>c c>s lh>li li>lh nh>ni ni>nh ph>f am>ao ao>am on>ao
		o>ou ou>o e>ei ei>e k>qu k>c qu>k w>u u>l l>u g>gu gu>g j>g g>j z>s s>z x>z z>x m>n n>m hu>u u>hu i>e e>i o>u u>o x>s s>x y>i`) {
		typed, meant, _ := strings.Cut(pair, ">")
		out = append(out, mixUp{[]rune(typed), []rune(meant)})
	}
	return out
}()

var mixUpsEnding, mixUpsStarting = func() (map[rune][]mixUp, map[rune][]mixUp) {
	ending, starting := map[rune][]mixUp{}, map[rune][]mixUp{}
	for _, m := range mixUps {
		last := m.meant[len(m.meant)-1]
		ending[last] = append(ending[last], m)
		if len(m.meant) > 1 {
			starting[m.meant[0]] = append(starting[m.meant[0]], m)
		}
	}
	return ending, starting
}()

// holds says whether a piece sits at a place of a word.
func holds(word []rune, at int, piece []rune) bool {
	if at < 0 || at+len(piece) > len(word) {
		return false
	}
	for i, letter := range piece {
		if word[at+i] != letter {
			return false
		}
	}
	return true
}

// nearKeys says whether two letters sit next to each other on a QWERTY keyboard.
func nearKeys(a, b rune) bool {
	return a >= 'a' && a <= 'z' && b >= 'a' && b <= 'z' && neighbors[a-'a'][b-'a']
}

var neighbors = func() (near [26][26]bool) {
	for a := range near {
		ax, ay := key(rune('a' + a))
		for b := range near {
			bx, by := key(rune('a' + b))
			near[a][b] = math.Abs(ax-bx) <= 1.3 && math.Abs(ay-by) <= 1
		}
	}
	return near
}()

// key is where a letter from a to z sits on a QWERTY keyboard.
func key(letter rune) (float64, float64) {
	for row, keys := range []string{"qwertyuiop", "asdfghjkl"} {
		if column := strings.IndexRune(keys, letter); column >= 0 {
			return float64(column) + 0.25*float64(row), float64(row)
		}
	}
	return float64(strings.IndexRune("zxcvbnm", letter)) + 0.75, 2
}

// Slips calls yield with every way of mistyping a word, without its accents, that Fix could undo, the word itself included; some come more than once.
func Slips(word string, yield func(typed string)) {
	bare := []rune(Bare(word))
	yield(string(bare))
	slip(bare, sureCost, func(typed []rune, cost int) {
		yield(string(typed))
		slip(typed, sureCost-cost, func(again []rune, _ int) { yield(string(again)) })
	})
}

// slip calls yield with every change of a kind Fix undoes to a word, no costlier than room, as its own copy.
func slip(word []rune, room int, yield func(typed []rune, cost int)) {
	put := func(cost, from, until int, middle ...rune) {
		if cost <= room {
			typed := make([]rune, 0, len(word)+2)
			yield(append(append(append(typed, word[:from]...), middle...), word[until:]...), cost)
		}
	}
	for i, letter := range word {
		if i+1 < len(word) && word[i+1] != letter {
			put(swapCost, i, i+2, word[i+1], letter)
		}
		put(doubleCost, i, i+1, letter, letter)
		if i+1 < len(word) {
			if letter == 'h' || word[i+1] == letter || (i > 0 && word[i-1] == letter) {
				put(missHalf, i, i+1)
			} else {
				put(missCost, i, i+1)
			}
		}
		for _, m := range mixUps {
			if holds(word, i, m.meant) {
				put(mixUpCost, i, i+len(m.meant), m.typed...)
			}
		}
	}
}
