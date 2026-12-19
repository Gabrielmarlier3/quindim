// Command gendict builds the word lists that the extension and the Android app fix words with, without any AI.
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
	"path/filepath"
	"runtime"
	"slices"
	"strconv"
	"strings"
	"sync"
	"unicode"
	"unicode/utf8"

	"proofreader/internal/words"
)

const dictionaryWords = 50_000

type sources struct {
	freq, englishFreq, english, allEnglish, rareEnglish, codespell, names, portuguese, european, lists string
	pt                                                                                                 checker
	jobs                                                                                               int
}

// alphabet has the letters a word of the full lists may have.
const alphabet = "abcdefghijklmnopqrstuvwxyzáàâãäåéèêëíìîïóòôõöøúùûüçñ"

// parts are what gendict writes, each on its own.
var parts = []struct {
	name string
	make func(sources) error
}{{"dictionary", dictionary}, {"portuguese", portuguese}, {"english", english}}

func main() {
	var from sources
	flag.StringVar(&from.freq, "freq", "", "Portuguese word frequency list, one \"word count\" per line, the most used first")
	flag.StringVar(&from.englishFreq, "english-freq", "", "English word frequency list, like the Portuguese one")
	flag.StringVar(&from.english, "english", "/usr/share/dict/american-english", "English word list with contractions, one word per line")
	flag.StringVar(&from.allEnglish, "all-english", "/usr/share/dict/american-english-large /usr/share/dict/british-english-large", "English word lists with the rare words too")
	flag.StringVar(&from.rareEnglish, "rare-english", "/usr/share/dict/american-english-insane /usr/share/dict/british-english-insane", "English word lists with the rarest words, only to leave them alone")
	flag.StringVar(&from.codespell, "codespell", "", "codespell dictionary.txt")
	flag.StringVar(&from.names, "names", "", "names to leave alone, one per line")
	flag.IntVar(&from.jobs, "jobs", max(1, runtime.NumCPU()/2), "how many words to work on at once")
	hunspell := flag.String("hunspell", "hunspell", "hunspell binary")
	flag.StringVar(&from.portuguese, "pt", "/usr/share/hunspell/pt_BR", "Portuguese hunspell dictionary")
	flag.StringVar(&from.european, "european", "/usr/share/hunspell/pt_PT", "European Portuguese hunspell dictionary, whose spellings are left alone")
	flag.StringVar(&from.lists, "lists", "../lists", "folder of the lists")
	only := flag.String("only", "", "the one part to write: dictionary, portuguese or english")
	flag.Parse()
	from.pt = speller(*hunspell, from.portuguese)
	var group sync.WaitGroup
	failures := make([]error, len(parts))
	for i, part := range parts {
		if *only == "" || *only == part.name {
			group.Go(func() { failures[i] = part.make(from) })
		}
	}
	group.Wait()
	if err := errors.Join(failures...); err != nil {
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

// countsOf reads a frequency list: its words in order and how often each is used.
func countsOf(path string) ([]string, map[string]int, error) {
	all, err := lines(path)
	if err != nil {
		return nil, nil, err
	}
	counts := map[string]int{}
	for i, line := range all {
		word, count, _ := strings.Cut(line, " ")
		all[i] = word
		counts[word], _ = strconv.Atoi(count)
	}
	return all, counts, nil
}

// entriesOf is the dictionary of misspellings.
func entriesOf(from sources) (map[string]string, error) {
	ordered, counts, err := countsOf(from.freq)
	if err != nil {
		return nil, err
	}
	english, err := lines(from.english)
	if err != nil {
		return nil, err
	}
	typos, err := lines(from.codespell)
	if err != nil {
		return nil, err
	}
	hardly, err := lines(filepath.Join(from.lists, "accents.txt"))
	if err != nil {
		return nil, err
	}
	mistakes, err := lines(filepath.Join(from.lists, "mistakes.txt"))
	if err != nil {
		return nil, err
	}
	return build(ordered[:min(len(ordered), dictionaryWords)], counts, english, typos, hardly, mistakes, from.pt)
}

// dictionary writes the misspellings with a single fix.
func dictionary(from sources) error {
	entries, err := entriesOf(from)
	if err != nil {
		return err
	}
	size, err := write(filepath.Join(from.lists, "data/dictionary.pack"), func(to io.Writer) error {
		for _, word := range slices.Sorted(maps.Keys(entries)) {
			fmt.Fprintf(to, "%s\t%s\n", word, entries[word])
		}
		return nil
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
	fmt.Printf("dictionary: %d fixes, %d ambiguous words, %d bytes\n", fixes, len(entries)-fixes, size)
	return nil
}

// portuguese writes the frequent Portuguese words, with those to leave alone, and every word of the language.
func portuguese(from sources) error {
	_, counts, err := countsOf(from.freq)
	if err != nil {
		return err
	}
	names, err := lines(from.names)
	if err != nil {
		return err
	}
	entries, err := entriesOf(from)
	if err != nil {
		return err
	}
	every, err := expand(from.portuguese)
	if err != nil {
		return err
	}
	for _, name := range append(names, slang...) {
		if lower := strings.ToLower(name); letters(lower) {
			every[lower] = true
		}
	}
	mistakes, err := lines(filepath.Join(from.lists, "mistakes.txt"))
	if err != nil {
		return err
	}
	known, err := frequent(counts, from.pt)
	if err != nil {
		return err
	}
	european, err := expand(from.european)
	if err != nil {
		return err
	}
	ofEnglish, _, err := wordsOf(from.allEnglish)
	if err != nil {
		return err
	}
	real := slipsIn(known, from.jobs, every, ofEnglish, european)
	for _, language := range []map[string]bool{every, ofEnglish, european} {
		maps.Copy(real, language)
	}
	never, err := words.OpenNever(filepath.Join(from.lists, "data/never.txt"))
	if err != nil {
		return err
	}
	protected := protect(words.NewFixer(words.Portuguese, known, nil, never), known, counts, from.jobs, real)
	for _, name := range names {
		if lower := strings.ToLower(name); entries[lower] != "" {
			protected[lower] = true
		}
	}
	for _, name := range surnames {
		delete(known, name)
		protected[name] = true
	}
	for _, line := range mistakes {
		if wrong, right, _ := strings.Cut(line, "\t"); right != "" {
			delete(known, wrong)
			delete(protected, wrong)
			delete(every, wrong)
		}
	}
	return save(from, "portuguese", "words.pack", known, protected, every)
}

// english writes the frequent English words, with those to leave alone, and every word of the language.
func english(from sources) error {
	_, ofPortuguese, err := countsOf(from.freq)
	if err != nil {
		return err
	}
	_, counts, err := countsOf(from.englishFreq)
	if err != nil {
		return err
	}
	scale := float64(total(ofPortuguese)) / float64(total(counts))
	for word, count := range counts {
		counts[word] = int(float64(count) * scale)
	}
	every, own, err := wordsOf(from.allEnglish)
	if err != nil {
		return err
	}
	real, _, err := wordsOf(from.rareEnglish)
	if err != nil {
		return err
	}
	names, err := lines(from.names)
	if err != nil {
		return err
	}
	for _, name := range append(names, slang...) {
		if lower := strings.ToLower(name); letters(lower) {
			every[lower] = true
		}
	}
	known := map[string]int{}
	for word, count := range counts {
		if count >= fewestUses && own[word] && len(word) > 1 {
			known[word] = words.Uses(words.Quarters(count))
		}
	}
	never, err := words.OpenNever(filepath.Join(from.lists, "data/never.txt"))
	if err != nil {
		return err
	}
	for word := range maps.Clone(every) {
		for _, ending := range []string{"e", "ed", "es", "er", "ers", "ing", "ation", "ations"} {
			if stem, found := strings.CutSuffix(word, "iz"+ending); found {
				every[stem+"is"+ending] = true
			}
		}
	}
	fixer := words.NewFixer(words.English, known, nil, never)
	maps.Copy(real, every)
	protected := protect(fixer, known, counts, from.jobs, real)
	for word, count := range counts {
		if count >= words.CommonEnough && letters(word) && !every[word] && fixer.Own(word, count) {
			every[word] = true
		}
	}
	return save(from, "english", "english.pack", known, protected, every)
}

// wordsOf reads English word lists: every word and name, lowercase, and the words alone, with their accents and without, as both are written.
func wordsOf(paths string) (every, own map[string]bool, err error) {
	every, own = map[string]bool{}, map[string]bool{}
	for _, path := range strings.Fields(paths) {
		all, err := lines(path)
		if err != nil {
			return nil, nil, err
		}
		for _, word := range all {
			if letters(word) {
				for _, spelling := range []string{word, words.Bare(word)} {
					every[strings.ToLower(spelling)] = true
					own[spelling] = true
				}
			}
		}
	}
	return every, own, nil
}

func total(counts map[string]int) int {
	sum := 0
	for _, count := range counts {
		sum += count
	}
	return sum
}

// save writes the two lists of a language: its frequent words with those to leave alone, and every word it has.
func save(from sources, name, file string, known map[string]int, protected, every map[string]bool) error {
	size, err := write(filepath.Join(from.lists, "data", file), func(to io.Writer) error { pack(to, known, protected); return nil })
	if err != nil {
		return err
	}
	var all []string
	for _, from := range []iter.Seq[string]{maps.Keys(every), maps.Keys(known), maps.Keys(protected)} {
		for word := range from {
			if strings.Trim(word, alphabet) == "" {
				all = append(all, word)
			}
		}
	}
	full, err := write(filepath.Join(from.lists, "full", name+".pack"), func(to io.Writer) error { return words.WriteKnown(to, alphabet, all) })
	if err != nil {
		return err
	}
	fmt.Printf("%s: %d frequent words, %d others to leave alone, %d bytes; %d words in all, %d bytes\n", name, len(known), len(protected), size, len(every), full)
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
		out = append(out, strings.Trim(scanner.Text(), " \r"))
	}
	return out, scanner.Err()
}

// pack writes the words in order, each as how many letters it shares with the one before, the rest of it and how often it is used.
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
func write(path string, fill func(io.Writer) error) (int, error) {
	var buffer bytes.Buffer
	zipped, err := gzip.NewWriterLevel(&buffer, gzip.BestCompression)
	if err != nil {
		return 0, err
	}
	if err := errors.Join(fill(zipped), zipped.Close()); err != nil {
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
