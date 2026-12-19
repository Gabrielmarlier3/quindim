// Command gencases writes texts and what the words package answers for them, for the tests that hold the copies of the algorithm in the extension and in the
// Android app to the same answers.
package main

import (
	"bufio"
	"compress/gzip"
	"encoding/json"
	"flag"
	"fmt"
	"maps"
	"math/rand/v2"
	"os"
	"path/filepath"
	"slices"
	"strings"

	"proofreader/internal/words"
)

// odd are texts that try the rules about what may be touched and where things are.
var odd = []string{
	"", " ", "nao", "nao ", "Nao sei ", "NAO SEI ", "voce e voce, voce! voce? ", "😀 é, voce veio ", "👨‍👩‍👧 nao sei 🇧🇷 voce ", "𝐧𝐚𝐨 sei se voce ", "voce\u0301 nao sei ", "ação nao e\u0301 ",
	"falei com a Ana Paes e o Antonio em Roma ", "falei com a ana e o antonio em roma ", "Joao veio com a familia ", "Béatrice saiu ", "a UE e o PE e o CE subiram o ipca ",
	"veja nao.com e voce@nao.com e nao/voce e nao:voce e a nao_voce ", "@nao #voce nao-voce voce-nao $nao \\nao nao( voce_ ", "nao1 2nao voce３ ", "de\u00adcla\u00adrar que nao ",
	"fim. Nao sei\nNao sei! Voce? Voce… Voce ", "linha um\n\n  Tambem nao ", "voce\u00a0nao\u2003sei\u3000voce ", "'nao' ’voce’ d'agua d’agua ", "i dont know teh man ", "Dont go. Im here ", "nao sei se dont existe ",
	"teh ", "dont ", "the india and california are far ", "quero um pinho e uma pcia ", "olha o caçete dele ", "aquela dobrinha da quimio que eu investig ", "derepente ogoverno caiu ", "aogra nao, AOGRA nao, Aogra nao ",
	"İstanbul nao fica aqui ", "ΣΑΣ nao sei ", "straße nao sei ", "ﬁm nao sei ", "ñao nao sei ", "日本 nao sei ", "nao\tvoce\r\nnao ", "\u0085nao sei ", "\ufeffnao sei ", "eu  nao   sei ", "nao…voce ", "nao—voce ", "“nao” «voce» ",
}

var portuguese = []string{"eu acho que %s foi isso ", "%s ", "ela disse: %s e foi embora. ", "%s quando ele chegou ", "a casa de %s, ali perto"}
var english = []string{"i think that the %s was there ", "%s ", "they said %s and went home "}

type answer = []any

// written is the file of cases: the score of each step of how often a word is used, and each locale, text and list of fixes as start, end, suggestion and whether it was a typo.
type written struct {
	Scores []int    `json:"scores"`
	Cases  []answer `json:"cases"`
}

func main() {
	folder := flag.String("lists", "../lists/data", "folder of the lists")
	texts := flag.String("texts", "", "file of texts to answer for, one per line, instead of made up ones")
	out := flag.String("out", "../lists/cases.json.gz", "file to write")
	flag.Parse()
	if err := run(*folder, *texts, *out); err != nil {
		fmt.Fprintln(os.Stderr, err)
		os.Exit(1)
	}
}

func run(folder, texts, out string) error {
	lists, err := words.Open(folder)
	if err != nil {
		return err
	}
	asked := [][2]string{}
	if texts == "" {
		asked = madeUp(lists)
	} else {
		file, err := os.Open(texts)
		if err != nil {
			return err
		}
		defer file.Close()
		for lines := bufio.NewScanner(file); lines.Scan(); {
			asked = append(asked, [2]string{"pt-BR", lines.Text()})
		}
	}
	cases := make([]answer, 0, len(asked))
	fixed := 0
	for _, ask := range asked {
		fixes := []answer{}
		for _, fix := range lists.Sure(ask[1], ask[0], func(string) bool { return false }) {
			fixes = append(fixes, answer{fix.Start, fix.End, fix.Suggestion, fix.Typo})
		}
		fixed += len(fixes)
		cases = append(cases, answer{ask[0], ask[1], fixes})
	}
	file, err := os.Create(filepath.Clean(out))
	if err != nil {
		return err
	}
	defer file.Close()
	zipped, err := gzip.NewWriterLevel(file, gzip.BestCompression)
	if err != nil {
		return err
	}
	encoder := json.NewEncoder(zipped)
	encoder.SetEscapeHTML(false)
	if err := encoder.Encode(written{words.Scores(), cases}); err != nil {
		return err
	}
	if err := zipped.Close(); err != nil {
		return err
	}
	fmt.Printf("%d texts, %d fixes\n", len(cases), fixed)
	return nil
}

// madeUp puts words of the lists, and slips in them, into sentences, the same ones each time.
func madeUp(lists *words.Lists) [][2]string {
	random := rand.New(rand.NewPCG(26, 12))
	var asked [][2]string
	for _, text := range odd {
		asked = append(asked, [2]string{"pt-BR", text}, [2]string{"en", text})
	}
	put := func(word string) {
		switch random.IntN(12) {
		case 0:
			word = strings.ToUpper(word[:1]) + word[1:]
		case 1:
			word = strings.ToUpper(word)
		}
		asked = append(asked, [2]string{"pt-BR", fmt.Sprintf(portuguese[random.IntN(len(portuguese))], word)})
		if random.IntN(6) == 0 {
			asked = append(asked, [2]string{"en", fmt.Sprintf(english[random.IntN(len(english))], word)})
		}
	}
	some := func(from []string, many int, do func(string)) {
		for range many {
			do(from[random.IntN(len(from))])
		}
	}
	frequent, protected, misspelled := lists.All()
	some(misspelled, 1500, put)
	some(protected, 800, put)
	some(frequent, 300, put)
	some(frequent, 3500, func(word string) {
		slips := map[string]bool{}
		words.Slips(word, func(typed string) { slips[typed] = true })
		put(slices.Sorted(maps.Keys(slips))[random.IntN(len(slips))])
	})
	some(frequent, 1200, func(word string) {
		letters := []rune(word)
		letters[random.IntN(len(letters))] = rune('a' + random.IntN(26))
		put(string(letters))
	})
	return asked
}
