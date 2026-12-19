package memory

import (
	"strings"
	"unicode"
	"unicode/utf16"
	"unicode/utf8"
)

func isLetter(r rune) bool {
	return unicode.IsLetter(r) || unicode.Is(unicode.Mn, r)
}

// Tokens returns each run of letters of text with its byte offsets.
func Tokens(text string) [][2]int {
	var out [][2]int
	start := -1
	for i, r := range text {
		if isLetter(r) {
			if start < 0 {
				start = i
			}
			continue
		}
		if start >= 0 {
			out = append(out, [2]int{start, i})
			start = -1
		}
	}
	if start >= 0 {
		out = append(out, [2]int{start, len(text)})
	}
	return out
}

// InAddress says whether a word is part of a link, e-mail, user name or code: a chunk without spaces holding digits, @, /, :, _ or a dot inside it.
func InAddress(text string, span [2]int) bool {
	start, end := span[0], span[1]
	for start > 0 {
		r, size := utf8.DecodeLastRuneInString(text[:start])
		if unicode.IsSpace(r) {
			break
		}
		start -= size
	}
	for end < len(text) {
		r, size := utf8.DecodeRuneInString(text[end:])
		if unicode.IsSpace(r) {
			break
		}
		end += size
	}
	chunk := text[start:end]
	for i, r := range chunk {
		switch {
		case unicode.IsDigit(r), r == '@', r == '/', r == ':', r == '_':
			return true
		case r == '.':
			next, _ := utf8.DecodeRuneInString(chunk[i+1:])
			if unicode.IsLetter(next) {
				return true
			}
		}
	}
	return false
}

// SameCase writes a suggestion with the capitals of the token it replaces.
func SameCase(token, suggestion string) string {
	if utf8.RuneCountInString(token) > 1 && strings.ToUpper(token) == token {
		return strings.ToUpper(suggestion)
	}
	if first, _ := utf8.DecodeRuneInString(token); unicode.IsUpper(first) {
		head, size := utf8.DecodeRuneInString(suggestion)
		return string(unicode.ToUpper(head)) + suggestion[size:]
	}
	return suggestion
}

// Units is the length of a text in UTF-16 code units, as JavaScript and Kotlin count it.
func Units(text string) int {
	n := 0
	for _, r := range text {
		n += utf16.RuneLen(r)
	}
	return n
}
