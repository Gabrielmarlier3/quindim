package memory

import (
	_ "embed"
	"strings"
)

//go:embed data/never.txt
var neverList string

var never = func() map[string]bool {
	words := map[string]bool{}
	for _, word := range strings.Fields(neverList) {
		words[word] = true
	}
	return words
}()

// Never says whether putting a suggestion in place of a text would write a word that only the person may write: one of the list that the text does not have.
func Never(original, suggestion string) bool {
	if original = strings.ToLower(original); original == strings.ToLower(suggestion) {
		return false
	}
	had := map[string]bool{}
	for _, span := range Tokens(original) {
		had[original[span[0]:span[1]]] = true
	}
	suggestion = strings.ToLower(suggestion)
	for _, span := range Tokens(suggestion) {
		if word := suggestion[span[0]:span[1]]; never[word] && !had[word] {
			return true
		}
	}
	return false
}
