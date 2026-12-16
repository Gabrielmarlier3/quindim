package memory

import (
	"bufio"
	"bytes"
	"compress/gzip"
	"crypto/sha256"
	_ "embed"
	"encoding/hex"
	"fmt"
	"strings"
)

//go:embed data/dictionary.tsv.gz
var dictionary []byte

// load copies the embedded dictionary into the database when it is not the one already there.
func (s *Store) load() error {
	sum := sha256.Sum256(dictionary)
	version := hex.EncodeToString(sum[:])
	var kept string
	if err := s.db.QueryRow(`SELECT COALESCE(MAX(value), '') FROM meta WHERE key = 'dictionary'`).Scan(&kept); err != nil {
		return fmt.Errorf("memory: read the dictionary version: %w", err)
	}
	if kept == version {
		return nil
	}
	zipped, err := gzip.NewReader(bytes.NewReader(dictionary))
	if err != nil {
		return fmt.Errorf("memory: open the dictionary: %w", err)
	}
	tx, err := s.db.Begin()
	if err != nil {
		return fmt.Errorf("memory: load the dictionary: %w", err)
	}
	defer tx.Rollback()
	if _, err := tx.Exec(`DELETE FROM dictionary`); err != nil {
		return fmt.Errorf("memory: empty the dictionary: %w", err)
	}
	insert, err := tx.Prepare(`INSERT OR REPLACE INTO dictionary (original, suggestion) VALUES (?, ?)`)
	if err != nil {
		return fmt.Errorf("memory: load the dictionary: %w", err)
	}
	defer insert.Close()
	lines := bufio.NewScanner(zipped)
	for lines.Scan() {
		original, suggestion, _ := strings.Cut(lines.Text(), "\t")
		if _, err := insert.Exec(original, suggestion); err != nil {
			return fmt.Errorf("memory: keep a dictionary word: %w", err)
		}
	}
	if err := lines.Err(); err != nil {
		return fmt.Errorf("memory: read the dictionary: %w", err)
	}
	if _, err := tx.Exec(`INSERT INTO meta (key, value) VALUES ('dictionary', ?) ON CONFLICT (key) DO UPDATE SET value = excluded.value`, version); err != nil {
		return fmt.Errorf("memory: keep the dictionary version: %w", err)
	}
	return tx.Commit()
}
