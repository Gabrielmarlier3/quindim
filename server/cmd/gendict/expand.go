package main

import (
	"regexp"
	"strings"
	"unicode/utf8"
)

// affix is a rule of a hunspell affix file: what it takes off a word and puts in place, the rules that may follow it and what the word must look like.
type affix struct {
	strip, add, then string
	fits             *regexp.Regexp
}

// affixes are the rules of an affix file by flag, each flag a single character.
type affixes struct {
	prefixes, suffixes map[rune][]affix
	forbidden          string
}

func readAffixes(path string) (*affixes, error) {
	all, err := lines(path)
	if err != nil {
		return nil, err
	}
	out := &affixes{prefixes: map[rune][]affix{}, suffixes: map[rune][]affix{}}
	compiled := map[string]*regexp.Regexp{}
	for _, line := range all {
		fields := strings.Fields(line)
		if len(fields) == 2 && fields[0] == "FORBIDDENWORD" {
			out.forbidden = fields[1]
		}
		if len(fields) < 5 || (fields[0] != "SFX" && fields[0] != "PFX") {
			continue
		}
		add, then, _ := strings.Cut(fields[3], "/")
		rule := affix{strip: strings.TrimPrefix(fields[2], "0"), add: strings.TrimPrefix(add, "0"), then: then}
		if fields[4] != "." {
			pattern := "^(?:" + fields[4] + ")"
			if fields[0] == "SFX" {
				pattern = "(?:" + fields[4] + ")$"
			}
			if compiled[pattern] == nil {
				if compiled[pattern], err = regexp.Compile(pattern); err != nil {
					return nil, err
				}
			}
			rule.fits = compiled[pattern]
		}
		flag, _ := utf8.DecodeRuneInString(fields[1])
		if fields[0] == "SFX" {
			out.suffixes[flag] = append(out.suffixes[flag], rule)
		} else {
			out.prefixes[flag] = append(out.prefixes[flag], rule)
		}
	}
	return out, nil
}

// grow calls yield with a word and every other one its flags make of it, with up to two suffixes and a prefix.
func (a *affixes) grow(word, flags string, yield func(string)) {
	if a.forbidden != "" && strings.Contains(flags, a.forbidden) {
		return
	}
	withPrefixes := func(grown string) {
		yield(grown)
		for _, flag := range flags {
			for _, rule := range a.prefixes[flag] {
				if strings.HasPrefix(grown, rule.strip) && (rule.fits == nil || rule.fits.MatchString(grown)) {
					yield(rule.add + grown[len(rule.strip):])
				}
			}
		}
	}
	var suffix func(word, flags string, left int)
	suffix = func(word, flags string, left int) {
		for _, flag := range flags {
			for _, rule := range a.suffixes[flag] {
				if !strings.HasSuffix(word, rule.strip) || (rule.fits != nil && !rule.fits.MatchString(word)) {
					continue
				}
				grown := word[:len(word)-len(rule.strip)] + rule.add
				withPrefixes(grown)
				if rule.then != "" && left > 1 {
					suffix(grown, rule.then, left-1)
				}
			}
		}
	}
	withPrefixes(word)
	suffix(word, flags, 2)
}

// expand returns every word a hunspell dictionary takes that is a single run of letters, lowercase.
func expand(dict string) (map[string]bool, error) {
	rules, err := readAffixes(dict + ".aff")
	if err != nil {
		return nil, err
	}
	stems, err := lines(dict + ".dic")
	if err != nil {
		return nil, err
	}
	out := map[string]bool{}
	for _, stem := range stems[1:] {
		stem, _, _ = strings.Cut(stem, "\t")
		word, flags, _ := strings.Cut(stem, "/")
		flags, _, _ = strings.Cut(flags, " ")
		rules.grow(word, flags, func(grown string) {
			if letters(grown) {
				out[strings.ToLower(grown)] = true
			}
		})
	}
	return out, nil
}
