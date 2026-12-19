package words

import (
	"bufio"
	"compress/gzip"
	"encoding/binary"
	"errors"
	"fmt"
	"io"
	"os"
	"slices"
	"strings"
)

// Known is every word of a language, as a graph whose edges have the place of the next ones, a letter, and if a word or a node ends there.
type Known struct {
	letters map[rune]uint32
	edges   []uint32
	root    uint32
}

const (
	edgeEnds = 1 << iota
	edgeLast
	letterShift = 2
	nextShift   = 8
	mostLetters = 1 << (nextShift - letterShift)
)

// follow walks a word down the graph and returns its last edge, or 0.
func (k *Known) follow(word string) uint32 {
	at, edge := k.root, uint32(0)
	for _, letter := range word {
		code, spelled := k.letters[letter]
		if !spelled || at == 0 {
			return 0
		}
		for k.edges[at]>>letterShift%mostLetters != code {
			if k.edges[at]&edgeLast != 0 {
				return 0
			}
			at++
		}
		edge = k.edges[at]
		at = edge >> nextShift
	}
	return edge
}

// Has says whether a lowercase word is one of the language.
func (k *Known) Has(word string) bool {
	return k.follow(word)&edgeEnds != 0
}

// Begins says whether some word of the language begins so.
func (k *Known) Begins(word string) bool {
	return k.follow(word) != 0
}

// OpenKnown reads what WriteKnown wrote.
func OpenKnown(path string) (*Known, error) {
	file, err := os.Open(path)
	if err != nil {
		return nil, fmt.Errorf("words: open a list: %w", err)
	}
	defer file.Close()
	zipped, err := gzip.NewReader(file)
	if err != nil {
		return nil, fmt.Errorf("words: open %s: %w", path, err)
	}
	in := bufio.NewReader(zipped)
	letters, err := in.ReadString('\n')
	if err != nil {
		return nil, fmt.Errorf("words: read %s: %w", path, err)
	}
	k := &Known{letters: map[rune]uint32{}, edges: make([]uint32, 1)}
	for _, letter := range strings.TrimSuffix(letters, "\n") {
		k.letters[letter] = uint32(len(k.letters))
	}
	start := uint32(1)
	for {
		head, err := in.ReadByte()
		if errors.Is(err, io.EOF) {
			return k, nil
		}
		back, backErr := binary.ReadUvarint(in)
		if err := errors.Join(err, backErr); err != nil {
			return nil, fmt.Errorf("words: read %s: %w", path, err)
		}
		next := uint32(0)
		if back > 0 {
			next = start - uint32(back)
		}
		k.edges = append(k.edges, next<<nextShift|uint32(head))
		if head&edgeLast != 0 {
			k.root, start = start, uint32(len(k.edges))
		}
	}
}

// WriteKnown writes the graph of some words: the alphabet in a line, then each edge as a byte and how far back the ones that follow it are.
func WriteKnown(to io.Writer, alphabet string, all []string) error {
	codes := map[rune]byte{}
	for _, letter := range alphabet {
		codes[letter] = byte(len(codes))
	}
	if len(codes) > mostLetters {
		return errors.New("words: the alphabet is too long")
	}
	out := bufio.NewWriter(to)
	out.WriteString(alphabet + "\n")
	slices.Sort(all)
	all = slices.Compact(all)

	type edge struct {
		code byte
		ends bool
		next uint32
	}
	open := make([][]edge, 1, 64)
	nodes := map[string]uint32{}
	written := uint32(1)
	// Closes the node of an open word after so many letters, writing its edges unless a node just like it was written before.
	closeNode := func(depth int) uint32 {
		edges := open[depth]
		if len(edges) == 0 {
			return 0
		}
		var key []byte
		for _, e := range edges {
			key = append(key, e.code<<1)
			if e.ends {
				key[len(key)-1]++
			}
			key = binary.LittleEndian.AppendUint32(key, e.next)
		}
		if at, known := nodes[string(key)]; known {
			return at
		}
		start := written
		for i, e := range edges {
			head := e.code << letterShift
			if e.ends {
				head |= edgeEnds
			}
			if i == len(edges)-1 {
				head |= edgeLast
			}
			out.WriteByte(head)
			back := uint64(0)
			if e.next > 0 {
				back = uint64(start - e.next)
			}
			out.Write(binary.AppendUvarint(nil, back))
			written++
		}
		nodes[string(key)] = start
		return start
	}
	closeTo := func(depth int) {
		for at := len(open) - 1; at > depth; at-- {
			next := closeNode(at)
			open = open[:at]
			open[at-1][len(open[at-1])-1].next = next
		}
	}
	var previous []rune
	for _, word := range all {
		letters := []rune(word)
		shared := 0
		for shared < min(len(letters), len(previous)) && letters[shared] == previous[shared] {
			shared++
		}
		closeTo(shared)
		for i := shared; i < len(letters); i++ {
			code, spelled := codes[letters[i]]
			if !spelled {
				return fmt.Errorf("words: %q has a letter outside the alphabet", word)
			}
			open[i] = append(open[i], edge{code: code, ends: i == len(letters)-1})
			open = append(open, nil)
		}
		previous = letters
	}
	closeTo(0)
	closeNode(0)
	return out.Flush()
}
