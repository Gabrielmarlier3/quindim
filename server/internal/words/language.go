package words

import "strings"

// language is what the search for a fix must know of one; a strict one undoes a mix-up only alone, in a long word and not at its end.
type language struct {
	mixUps           []mixUp
	ending, starting map[rune][]mixUp
	alone            string
	growths          []string
	closings         []string
	strict, compound bool
	beginnings       []string
	endings          []string
}

// mixUp is a way of writing a sound taken for another, without accents.
type mixUp struct {
	typed, meant []rune
}

// Portuguese takes its mix-ups mostly from the replacement pairs of the Portuguese dictionary of LanguageTool.
var Portuguese = newLanguage(`ch>x x>ch ss>c c>ss sc>c c>sc xc>c c>xc ss>sc sc>ss s>ss ss>s s>c c>s lh>li li>lh nh>ni ni>nh ph>f am>ao ao>am on>ao
	o>ou ou>o e>ei ei>e k>qu k>c qu>k w>u u>l l>u g>gu gu>g j>g g>j z>s s>z x>z z>x m>n n>m hu>u u>hu i>e e>i o>u u>o x>s s>x y>i`,
	"aeoé", "zinho zinha zinhos zinhas inho inha inhos inhas ao oes ona onas issimo issima issimos issimas mente", []string{"", "a", "o", "e", "as", "os"})

// English mixes up its unstressed vowels above all.
var English = strict(newLanguage(`ie>ei ei>ie a>e e>a e>i i>e a>i i>a o>a a>o o>e e>o o>u u>o ea>ee ee>ea ou>o o>ou c>s s>c k>c c>k ck>k k>ck c>ck s>z z>s f>ph ph>f sh>ch ch>sh
	t>s s>t y>i i>y ey>y y>ey w>wh wh>w j>g g>j ks>x cs>x x>cs er>or or>er er>re re>er sc>c c>sc gh>f f>gh qu>kw kw>qu`,
	"ai", "ish ness less like wise proof free", []string{""}))

func strict(l *language) *language {
	l.strict, l.compound = true, true
	l.beginnings = strings.Fields("re de un non over out pre anti multi co sub super mis")
	l.endings = strings.Fields("s es ed er ers ing y able ly")
	return l
}

func newLanguage(pairs, alone, growths string, closings []string) *language {
	l := &language{ending: map[rune][]mixUp{}, starting: map[rune][]mixUp{}, alone: alone, growths: strings.Fields(growths), closings: closings}
	for _, pair := range strings.Fields(pairs) {
		typed, meant, _ := strings.Cut(pair, ">")
		m := mixUp{[]rune(typed), []rune(meant)}
		last := m.meant[len(m.meant)-1]
		l.mixUps = append(l.mixUps, m)
		l.ending[last] = append(l.ending[last], m)
		if len(m.meant) > 1 {
			l.starting[m.meant[0]] = append(l.starting[m.meant[0]], m)
		}
	}
	return l
}
