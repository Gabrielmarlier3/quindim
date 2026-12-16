// Command gendict builds the word lists the server embeds to fix words without the model.
package main

import (
	"bufio"
	"bytes"
	"compress/gzip"
	"flag"
	"fmt"
	"os"
	"os/exec"
	"sort"
	"strconv"
	"strings"
	"unicode"
	"unicode/utf8"
)

func main() {
	freq := flag.String("freq", "", "Portuguese word frequency list, one \"word count\" per line")
	english := flag.String("english", "", "English word list with contractions, one word per line")
	codespell := flag.String("codespell", "", "codespell dictionary.txt")
	hunspell := flag.String("hunspell", "hunspell", "hunspell binary")
	ptDict := flag.String("pt", "/usr/share/hunspell/pt_BR", "Portuguese hunspell dictionary")
	out := flag.String("out", "internal/memory/data/dictionary.tsv.gz", "file of misspellings to write")
	words := flag.String("words", "internal/memory/data/words.tsv.gz", "file of words to guess from to write")
	flag.Parse()
	if err := run(*freq, *english, *codespell, *out, *words, speller(*hunspell, *ptDict)); err != nil {
		fmt.Fprintln(os.Stderr, err)
		os.Exit(1)
	}
}

// speller returns the words of a list that hunspell accepts.
func speller(binary, dict string) checker {
	return func(words []string) (map[string]bool, error) {
		cmd := exec.Command(binary, "-i", "utf-8", "-d", dict, "-G")
		cmd.Stdin = strings.NewReader(strings.Join(words, "\n") + "\n")
		cmd.Stderr = os.Stderr
		output, err := cmd.Output()
		if err != nil {
			return nil, fmt.Errorf("run hunspell: %w", err)
		}
		accepted := map[string]bool{}
		for _, word := range strings.Fields(string(output)) {
			accepted[word] = true
		}
		return accepted, nil
	}
}

func run(freq, english, codespell, out, words string, pt checker) error {
	portuguese, err := lines(freq)
	if err != nil {
		return err
	}
	counts := map[string]int{}
	for i, line := range portuguese {
		word, count, _ := strings.Cut(line, " ")
		portuguese[i] = word
		counts[word], _ = strconv.Atoi(count)
	}
	englishWords, err := lines(english)
	if err != nil {
		return err
	}
	typos, err := lines(codespell)
	if err != nil {
		return err
	}
	entries, err := build(portuguese, counts, englishWords, typos, pt)
	if err != nil {
		return err
	}
	size, err := write(out, entries)
	if err != nil {
		return err
	}
	fixes := 0
	for _, fix := range entries {
		if fix != "" {
			fixes++
		}
	}
	fmt.Printf("%d fixes, %d ambiguous words, %d bytes\n", fixes, len(entries)-fixes, size)

	list, err := guessable(portuguese, counts, englishWords, pt)
	if err != nil {
		return err
	}
	if size, err = write(words, list); err != nil {
		return err
	}
	protected := 0
	for _, count := range list {
		if count == "" {
			protected++
		}
	}
	fmt.Printf("%d words to guess from, %d protected words, %d bytes\n", len(list)-protected, protected, size)
	return nil
}

func lines(path string) ([]string, error) {
	file, err := os.Open(path)
	if err != nil {
		return nil, err
	}
	defer file.Close()
	var out []string
	scanner := bufio.NewScanner(file)
	for scanner.Scan() {
		out = append(out, strings.TrimSpace(scanner.Text()))
	}
	return out, scanner.Err()
}

// write keeps the entries, sorted and gzipped, and returns the size of the file.
func write(path string, entries map[string]string) (int, error) {
	keys := make([]string, 0, len(entries))
	for key := range entries {
		keys = append(keys, key)
	}
	sort.Strings(keys)
	var buffer bytes.Buffer
	zipped, err := gzip.NewWriterLevel(&buffer, gzip.BestCompression)
	if err != nil {
		return 0, err
	}
	for _, key := range keys {
		fmt.Fprintf(zipped, "%s\t%s\n", key, entries[key])
	}
	if err := zipped.Close(); err != nil {
		return 0, err
	}
	return buffer.Len(), os.WriteFile(path, buffer.Bytes(), 0o644)
}

func letters(word string) bool {
	return word != "" && !strings.ContainsFunc(word, func(r rune) bool { return !unicode.IsLetter(r) })
}

func title(word string) string {
	first, size := utf8.DecodeRuneInString(word)
	return string(unicode.ToUpper(first)) + word[size:]
}
