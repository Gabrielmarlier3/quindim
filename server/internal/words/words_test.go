package words

import (
	"strings"
	"testing"
)

func open(t *testing.T) *Lists {
	t.Helper()
	lists, err := Open("../../../lists/data")
	if err != nil {
		t.Fatalf("Open: %v", err)
	}
	return lists
}

func accepted(string) bool { return false }

func sureOf(lists *Lists, text, locale string, declined func(string) bool) string {
	var got []string
	for _, fix := range lists.Sure(text, locale, declined) {
		got = append(got, fix.Original+">"+fix.Suggestion)
	}
	return strings.Join(got, " ")
}

func TestSureFixesTyposButNotNamesTagsOrAcronyms(t *testing.T) {
	lists := open(t)
	for text, want := range map[string]string{
		"eu tive um porblema aogra ":                               "porblema>problema aogra>agora",
		"isso fica muito lonje daqui ":                             "lonje>longe",
		"Joao veio com a familia ":                                 "familia>família",
		"Voce veio. Nao sei ":                                      "Voce>Você Nao>Não",
		"Porblema com o Porblema ":                                 "",
		"ele fez @porblema #aogra PORBLEMA porblema-aogra aogra2 ": "",
		"Béatrice saiu e vai de\u00adcla\u00adrar isso ":           "",
		"falei com a Ana Paes e o Antonio em Roma ":                "",
		"falei com a ana e o antonio em roma ":                     "",
		"a UE e o PE e o CE subiram o ipca ":                       "",
		"aquela dobrinha da quimio que eu investig ":               "",
		"the problm is that california and india are far ":         "problm>problem",
		"i recieved teh packge yesterday, tahnks for yuor help ":   "recieved>received teh>the packge>package tahnks>thanks yuor>your",
		"another rumour says they will organise the colour ":       "",
		"el problema es que los niños necesita negocios ":          "",
		"fui na padaria e comprei cafe ate tarde ":                 "cafe>café ate>até",
		"a forca e a copia do macos ":                              "",
		"i dont know what they said about teh man ":                "dont>don't teh>the",
		"nao sei se dont existe aqui ":                             "nao>não",
	} {
		if got := sureOf(lists, text, "pt-BR", accepted); got != want {
			t.Errorf("%q: got %q, want %q", text, got, want)
		}
	}
	if got := sureOf(lists, "eu vou aogra e nao volto ", "pt-BR", func(word string) bool { return word == "aogra" }); got != "nao>não" {
		t.Errorf("after turning a fix down: %q", got)
	}
	if got := sureOf(lists, "nao ", "en", accepted); got != "" {
		t.Errorf("a lone Portuguese word for an English reader: %q", got)
	}
}

func TestSureCountsPlacesAsJavaScriptDoes(t *testing.T) {
	fixes := open(t).Sure("😀 é, voce veio ", "pt-BR", accepted)
	if len(fixes) != 1 || fixes[0] != (Fix{Start: 6, End: 10, Original: "voce", Suggestion: "você"}) {
		t.Fatalf("fixes %+v", fixes)
	}
}
