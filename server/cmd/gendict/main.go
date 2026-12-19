// Command gendict builds the word lists the server embeds to fix words without the model.
package main

import (
	"bufio"
	"bytes"
	"compress/gzip"
	"errors"
	"flag"
	"fmt"
	"io"
	"iter"
	"maps"
	"os"
	"os/exec"
	"runtime"
	"slices"
	"strconv"
	"strings"
	"unicode"
	"unicode/utf8"

	"proofreader/internal/words"
)

const dictionaryWords = 50_000

type sources struct {
	freq, english, codespell, names, stems, never string
	pt, en                                        checker
	jobs                                          int
}

func main() {
	var from sources
	flag.StringVar(&from.freq, "freq", "", "Portuguese word frequency list, one \"word count\" per line, the most used first")
	flag.StringVar(&from.english, "english", "", "English word list with contractions, one word per line")
	flag.StringVar(&from.codespell, "codespell", "", "codespell dictionary.txt")
	flag.StringVar(&from.names, "names", "", "names to leave alone, one per line")
	flag.IntVar(&from.jobs, "jobs", max(1, runtime.NumCPU()/2), "how many hunspell processes to ask at once")
	hunspell := flag.String("hunspell", "hunspell", "hunspell binary")
	pt := flag.String("pt", "/usr/share/hunspell/pt_BR", "Portuguese hunspell dictionary")
	en := flag.String("en", "/usr/share/hunspell/en_US", "English hunspell dictionary")
	out := flag.String("out", "../lists/data/dictionary.pack", "file of misspellings to write")
	list := flag.String("words", "../lists/data/words.pack", "file of words to guess from to write")
	never := flag.String("never", "../lists/data/never.txt", "words nothing automatic may write, one per line")
	flag.Parse()
	from.stems, from.never = *pt+".dic", *never
	from.pt, from.en = speller(*hunspell, *pt), speller(*hunspell, *en)
	if err := run(from, *out, *list); err != nil {
		fmt.Fprintln(os.Stderr, err)
		os.Exit(1)
	}
}

// speller returns the words of a list that hunspell accepts.
func speller(binary, dict string) checker {
	return func(words iter.Seq[string]) (map[string]bool, error) {
		cmd := exec.Command(binary, "-i", "utf-8", "-d", dict, "-G")
		cmd.Stderr = os.Stderr
		in, err := cmd.StdinPipe()
		if err != nil {
			return nil, fmt.Errorf("open hunspell: %w", err)
		}
		out, err := cmd.StdoutPipe()
		if err != nil {
			return nil, fmt.Errorf("open hunspell: %w", err)
		}
		if err := cmd.Start(); err != nil {
			return nil, fmt.Errorf("start hunspell: %w", err)
		}
		sent := make(chan error, 1)
		go func() { sent <- send(in, words) }()
		accepted := map[string]bool{}
		answers := bufio.NewScanner(out)
		for answers.Scan() {
			if word := strings.TrimSpace(answers.Text()); word != "" {
				accepted[word] = true
			}
		}
		if err := errors.Join(answers.Err(), <-sent, cmd.Wait()); err != nil {
			return nil, fmt.Errorf("run hunspell: %w", err)
		}
		return accepted, nil
	}
}

func send(in io.WriteCloser, words iter.Seq[string]) error {
	buffered := bufio.NewWriterSize(in, 1<<16)
	for word := range words {
		buffered.WriteString(word)
		buffered.WriteByte('\n')
	}
	return errors.Join(buffered.Flush(), in.Close())
}

func run(from sources, out, list string) error {
	portuguese, err := lines(from.freq)
	if err != nil {
		return err
	}
	counts := map[string]int{}
	for i, line := range portuguese {
		word, count, _ := strings.Cut(line, " ")
		portuguese[i] = word
		counts[word], _ = strconv.Atoi(count)
	}
	english, err := lines(from.english)
	if err != nil {
		return err
	}
	typos, err := lines(from.codespell)
	if err != nil {
		return err
	}
	entries, err := build(portuguese[:min(len(portuguese), dictionaryWords)], counts, english, typos, from.pt)
	if err != nil {
		return err
	}
	size, err := write(out, func(to io.Writer) {
		for _, word := range slices.Sorted(maps.Keys(entries)) {
			fmt.Fprintf(to, "%s\t%s\n", word, entries[word])
		}
	})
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

	names, err := lines(from.names)
	if err != nil {
		return err
	}
	stems, err := lines(from.stems)
	if err != nil {
		return err
	}
	for i, stem := range stems {
		stems[i], _, _ = strings.Cut(stem, "/")
	}
	known, err := frequent(counts, from.pt)
	if err != nil {
		return err
	}
	never, err := words.OpenNever(from.never)
	if err != nil {
		return err
	}
	protected, err := protect(known, counts, never, from.pt, from.en, from.jobs, english, names, stems)
	if err != nil {
		return err
	}
	for _, name := range names {
		if lower := strings.ToLower(name); entries[lower] != "" {
			protected[lower] = true
		}
	}
	if size, err = write(list, func(to io.Writer) { pack(to, known, protected) }); err != nil {
		return err
	}
	fmt.Printf("%d frequent words, %d others to leave alone, %d bytes\n", len(known), len(protected), size)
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

// pack writes the words in order, each as how many letters it shares with the one before, as a letter from A on, the rest of it and, for a known one,
// how often it is used, in quarters of a power of two.
func pack(to io.Writer, known map[string]int, protected map[string]bool) {
	all := slices.Collect(maps.Keys(known))
	all = slices.AppendSeq(all, maps.Keys(protected))
	slices.Sort(all)
	previous := ""
	for _, word := range all {
		shared := 0
		for shared < min(len(word), len(previous)) && word[shared] == previous[shared] {
			shared++
		}
		fmt.Fprintf(to, "%c%s", 'A'+shared, word[shared:])
		if count := known[word]; count > 0 {
			fmt.Fprintf(to, "\t%d", words.Quarters(count))
		}
		fmt.Fprintln(to)
		previous = word
	}
}

// write keeps what fill writes, gzipped, and returns the size of the file.
func write(path string, fill func(io.Writer)) (int, error) {
	var buffer bytes.Buffer
	zipped, err := gzip.NewWriterLevel(&buffer, gzip.BestCompression)
	if err != nil {
		return 0, err
	}
	fill(zipped)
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
