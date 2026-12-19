package words

import (
	"math/rand/v2"
	"os"
	"slices"
	"testing"
)

func TestFixUndoesOnlySureSlips(t *testing.T) {
	fixer := NewFixer(Portuguese, map[string]int{
		"agora": 90000, "problema": 50000, "muito": 80000, "homem": 40000, "jeito": 30000, "exceção": 4000, "também": 90000, "nenhum": 20000,
		"não": 900000, "você": 700000, "governo": 9000, "dobra": 900, "sobrinha": 5000, "investigar": 3000, "investir": 2500, "raro": 50,
		"público": 8000, "publico": 7000, "picar": 400, "pica": 900, "conduta": 2000,
	}, map[string]bool{"agroa": true}, map[string]bool{"pica": true})
	for typed, want := range map[string]string{
		"aogra": "agora", "porblema": "problema", "muiito": "muito", "geito": "jeito", "excessão": "exceção", "tanbém": "também", "tmabem": "também", "nào": "não", "voec": "você",
		"nennhum": "nenhum", "agroa": "", "agora": "", "ogoverno": "", "dobrinha": "", "investig": "", "rraro": "", "publlico": "", "pcia": "", "fonduta": "", "xxxxxx": "", "": "",
	} {
		got, sure := fixer.Fix(typed)
		if got != want || sure != (want != "") {
			t.Errorf("%q: got %q (%v), want %q", typed, got, sure, want)
		}
	}
}

func TestNeverLooksAtWhatTheTextAlreadyHas(t *testing.T) {
	lists := open(t)
	for _, c := range []struct {
		original, suggestion string
		want                 bool
	}{{"ipca", "pica", true}, {"Pcia", "Pica", true}, {"pica", "pica", false}, {"a pica", "à pica", false}, {"porblema", "problema", false}} {
		if got := lists.Never(c.original, c.suggestion); got != c.want {
			t.Errorf("%s to %s: got %v", c.original, c.suggestion, got)
		}
	}
}

// TestSlipsCoversWhatFixUndoes types words at random and checks that gendict would know of every word that could be changed.
func TestSlipsCoversWhatFixUndoes(t *testing.T) {
	random := rand.New(rand.NewPCG(1, 2))
	for _, word := range []string{"caminho", "homens", "pressao", "agoraque", "arrozal", "chuvosa", "guerreiro"} {
		fixer := NewFixer(Portuguese, map[string]int{word: CommonEnough}, nil, nil)
		slips := map[string]bool{}
		Portuguese.Slips(word, func(typed string) { slips[typed] = true })
		reached := 0
		for range 60_000 {
			typed := []rune(word)
			for range 1 + random.IntN(2) {
				i := random.IntN(len(typed))
				letter := rune(alphabet[random.IntN(len(alphabet))])
				switch random.IntN(6) {
				case 0:
					typed[i] = letter
				case 1:
					typed = slices.Insert(typed, i, letter)
				case 2:
					typed = slices.Insert(typed, i, typed[i])
				case 3:
					typed = slices.Delete(typed, i, i+1)
				case 4:
					if i+1 < len(typed) {
						typed[i], typed[i+1] = typed[i+1], typed[i]
					}
				case 5:
					if m := Portuguese.mixUps[random.IntN(len(Portuguese.mixUps))]; holds(typed, i, m.meant) {
						typed = slices.Concat(typed[:i], m.typed, typed[i+len(m.meant):])
					}
				}
			}
			if _, sure := fixer.Likely(string(typed)); sure {
				if reached++; !slips[string(typed)] {
					t.Fatalf("%s becomes %s but is not among its slips", string(typed), word)
				}
			}
		}
		if reached < 100 {
			t.Fatalf("%s: only %d typos were undone", word, reached)
		}
	}
}

// TestNothingLeadsToANeverWord tries, in both languages, the slips of some words of the list, or of all of them with QUINDIM_EVAL_NEVER, and the whole dictionary.
func TestNothingLeadsToANeverWord(t *testing.T) {
	lists := open(t)
	check := func(word string) {
		for _, this := range lists.tokens(word, accepted) {
			for _, tongue := range []*language{Portuguese, English} {
				if fix, _ := lists.fixIn(tongue, this); lists.Never(this.word, fix) {
					t.Errorf("%s would become %s", this.word, fix)
				}
			}
		}
	}
	tried := 0
	for word := range lists.never {
		if tried++; tried > 25 && os.Getenv("QUINDIM_EVAL_NEVER") == "" {
			break
		}
		Portuguese.Slips(word, check)
		English.Slips(word, check)
	}
	for word := range lists.dictionary {
		check(word)
	}
}
