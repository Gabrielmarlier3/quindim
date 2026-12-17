package memory

import (
	"database/sql"
	"errors"
	"fmt"
	"strings"
)

// Lookup returns, for those of the lowercase words that have a sure fix, that fix: from the dictionary, or learned from the model for a word the dictionary does not know. It never writes a word that only the person may write.
func (s *Store) Lookup(locale string, words []string) (map[string]Word, error) {
	found := map[string]Word{}
	for _, original := range words {
		var declined bool
		if err := s.db.QueryRow(`SELECT EXISTS (SELECT 1 FROM declined WHERE locale = ? AND original = ?)`, locale, original).Scan(&declined); err != nil {
			return nil, fmt.Errorf("memory: read a declined word: %w", err)
		}
		if declined {
			continue
		}
		var word Word
		err := s.db.QueryRow(`SELECT suggestion FROM dictionary WHERE original = ?`, original).Scan(&word.Suggestion)
		if errors.Is(err, sql.ErrNoRows) {
			err = s.db.QueryRow(`SELECT suggestion, kind, reason FROM words WHERE locale = ? AND original = ? AND blocked = 0 AND agreements >= ?`, locale, original, wordAgreements).Scan(&word.Suggestion, &word.Kind, &word.Reason)
		}
		if errors.Is(err, sql.ErrNoRows) {
			continue
		}
		if err != nil {
			return nil, fmt.Errorf("memory: look up a word: %w", err)
		}
		if word.Suggestion != "" && !Never(original, word.Suggestion) {
			found[original] = word
		}
	}
	return found, nil
}

// Common says whether a lowercase word is one of the frequent Portuguese words.
func (s *Store) Common(word string) bool {
	return s.fixer.counts[word] > 0
}

// Name says whether a lowercase word that a fix would change is known as a name too.
func (s *Store) Name(word string) bool {
	return s.fixer.protected[word]
}

// Typos returns, for those of the lowercase words that are a slip in a frequent Portuguese word, that word, unless something learned or turned down says otherwise.
func (s *Store) Typos(locale string, words []string) (map[string]string, error) {
	found := map[string]string{}
	for _, original := range words {
		fix, sure := s.fixer.Fix(original)
		if !sure {
			continue
		}
		var kept bool
		if err := s.db.QueryRow(`SELECT EXISTS (SELECT 1 FROM declined WHERE locale = ? AND original = ?)
			OR EXISTS (SELECT 1 FROM dictionary WHERE original = ?)
			OR EXISTS (SELECT 1 FROM words WHERE locale = ? AND original = ? AND (blocked = 1 OR suggestion <> ?))`,
			locale, original, original, locale, original, fix).Scan(&kept); err != nil {
			return nil, fmt.Errorf("memory: check a typo: %w", err)
		}
		if !kept {
			found[original] = fix
		}
	}
	return found, nil
}

// Decline keeps a word from being fixed without the model ever again, after the person turned its fix down.
func (s *Store) Decline(locale, word string) error {
	if _, err := s.db.Exec(`INSERT OR IGNORE INTO declined (locale, original) VALUES (?, ?)`, locale, strings.ToLower(word)); err != nil {
		return fmt.Errorf("memory: decline a word: %w", err)
	}
	return s.Block(locale, word)
}
